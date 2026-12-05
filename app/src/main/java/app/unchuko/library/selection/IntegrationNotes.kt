/*
 * Library bulk selection: how LibraryScreen wires the pieces in this package (to do once the list-view branch,
 * which owns LibraryScreen.kt and the item card/row composables, has merged).
 *
 * Already in place (no LibraryScreen change needed for these):
 *  - LibraryViewModel: selected: StateFlow<Set<Long>>, selectionMode: StateFlow<Boolean>,
 *    selectionBusy: StateFlow<Boolean>, openPlayer: Flow<SelectionPlayTarget>, messages (existing snackbar flow),
 *    and startSelection(id), toggleSelection(id), selectAll(), clearSelection(), playSelection(),
 *    addSelectionToQueue(), hideSelection(), deleteSelection().
 *    The selection is pruned to the visible items on every list change (folder, search, items deleted/hidden)
 *    and cleared on a segment change. Every action clears it. Hide/Delete run sequentially in viewModelScope,
 *    each item atomically (NonCancellable), and post one summary to `messages`, e.g.
 *    "Deleted 5 · 1 couldn't be deleted".
 *  - di/Modules.kt passes playback = playerPlayback(PlayerController).
 *  - PlayerRoute shows whichever video of the queue is playing (videoShown), so a queue of videos advances.
 *
 * 1. AppShell (one line): give LibraryScreen an "open Now Playing" callback, next to onPlay:
 *
 *        Tab.Library -> LibraryScreen(
 *            vm = koinViewModel(),
 *            onPlay = { id, audio -> nav.navigate(Player(id, audio)) },
 *            onOpenNowPlaying = { nav.navigate(NowPlaying) { launchSingleTop = true } },
 *        )
 *
 * 2. LibraryScreen state and effects:
 *
 *        val selected by vm.selected.collectAsStateWithLifecycle()
 *        val selectionMode by vm.selectionMode.collectAsStateWithLifecycle()
 *        val busy by vm.selectionBusy.collectAsStateWithLifecycle()
 *        var confirmBulkDelete by remember { mutableStateOf(false) }
 *
 *        LaunchedEffect(vm) {
 *            vm.openPlayer.collect {
 *                when (it) {
 *                    SelectionPlayTarget.NowPlaying -> onOpenNowPlaying()
 *                    // The queue is already playing this item: the Player route reattaches, no restart.
 *                    is SelectionPlayTarget.Video -> onPlay(it.itemId, false)
 *                }
 *            }
 *        }
 *        SelectionBackHandler(enabled = selectionMode, onBack = vm::clearSelection)
 *
 *    Do NOT route the audio case through onPlay(id, true): PlayerRoute replaces the queue with the whole music
 *    library for audio items, which would throw the selection away.
 *
 * 3. Items (card and row alike; they take selectionMode, selected, onClick, onLongClick):
 *
 *        LibraryCard / LibraryRow(
 *            item = item,
 *            selectionMode = selectionMode,
 *            selected = item.id in selected,
 *            onClick = { if (selectionMode) vm.toggleSelection(item.id) else onPlay(item.id, false) },
 *            onLongClick = { if (selectionMode) vm.toggleSelection(item.id) else vm.startSelection(item.id) },
 *        )
 *
 *    Long-press used to open LibraryItemMenu (Play audio only, Share file, single Hide/Delete). With long-press
 *    taken by selection that menu needs another entry point (e.g. a "More" button on the row/card); decide with
 *    the owner. Until then single Hide/Delete are reachable through a one-item selection.
 *
 * 4. Top bar: wrap the CollapsingLargeTitleScaffold in a Box and lay the selection bar over the header's 44dp
 *    top bar (the scaffold pads its header by the status bar; do the same). The big title, search field and
 *    segmented control stay; the selection bar is opaque and only covers the thin top bar.
 *
 *        Box(Modifier.fillMaxSize()) {
 *            CollapsingLargeTitleScaffold(...) { ... }
 *            if (selectionMode) {
 *                LibrarySelectionTopBar(
 *                    count = selected.size,
 *                    allSelected = LibrarySelection.allSelected(selected, state.items.map { it.id }),
 *                    onSelectAll = vm::selectAll,
 *                    onClear = vm::clearSelection,
 *                    modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars),
 *                )
 *                // action bar, see 5
 *            }
 *        }
 *
 * 5. Action bar: the shell draws the mini player + tab bar as an overlay at the bottom of the tab pages and
 *    publishes its height as LocalBottomInset (AppShell: `LocalBottomInset provides overlayHeight`). No shell
 *    change: put the bar at the bottom of the same Box, lifted by that inset, and grow the list's bottom
 *    contentPadding by the bar's measured height so the last items can scroll above it.
 *
 *        var actionBarHeight by remember { mutableStateOf(0.dp) }
 *        LibrarySelectionActionBar(
 *            onPlay = vm::playSelection,
 *            onQueue = vm::addSelectionToQueue,
 *            onHide = vm::hideSelection,
 *            onDelete = { confirmBulkDelete = true },
 *            enabled = !busy,
 *            modifier = Modifier
 *                .align(Alignment.BottomCenter)
 *                .padding(bottom = LocalBottomInset.current)
 *                .onSizeChanged { actionBarHeight = with(density) { it.height.toDp() } },
 *        )
 *        // list: contentPadding bottom = LocalBottomInset.current + 20.dp + if (selectionMode) actionBarHeight else 0.dp
 *
 *    The shell's SnackbarHost sits just above that overlay, i.e. where the action bar is; that's fine because
 *    every action ends selection mode before its snackbar appears.
 *
 * 6. Bulk delete confirmation (same wording and buttons as the Library's single Delete):
 *
 *        if (confirmBulkDelete && selectionMode) {
 *            BulkDeleteConfirmDialog(
 *                count = selected.size,
 *                kind = if (state.segment == 1) MediaKind.Audio else MediaKind.Video,
 *                onCancel = { confirmBulkDelete = false },
 *                onDelete = {
 *                    confirmBulkDelete = false
 *                    vm.deleteSelection()
 *                },
 *            )
 *        }
 *
 *    Hide needs no confirmation (single Hide has none) and follows the same HiddenStore path and rules.
 *
 * Add to queue: appends to the current Media3 queue; with nothing loaded it plays the selection like Play. Items
 * already queued are added again (like a music app's "Add to queue"). In the Videos segment the appended videos
 * play after the current item; if that's music in Now Playing they presumably play without a picture there until
 * "Show video" (not yet checked on a device).
 */
package app.unchuko.library.selection
