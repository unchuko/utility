package app.unchuko.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

/**
 * Keeps the Library's list loaded while another tab shows (transition audit F14), so the first swipe or tap to
 * Library lands on its items instead of an empty frame. Call it in the Tabs destination: [vm] is then the same
 * instance the Library page uses (same ViewModelStoreOwner and key). Only the data is warmed (one Room query
 * subscription and the view-mode setting while started), not the page's composition or thumbnails.
 */
@Composable
fun PrewarmLibrary(vm: LibraryViewModel = koinViewModel()) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(vm, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // Both: the page draws no grid or list until its view mode (null at first) is read.
            launch { vm.state.collect { } }
            launch { vm.viewModes.collect { } }
        }
    }
}
