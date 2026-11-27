package cz.kalendar.ui

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun KalendarApp(vm: CalendarViewModel = viewModel()) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val backStack by vm.backStack.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    Formats.is24Hour = DateFormat.is24HourFormat(context)

    // Uživatel mohl oprávnění změnit v nastavení systému.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.recheckPermission() }

    LaunchedEffect(vm) {
        vm.messages.collect { snackbarHostState.showSnackbar(it) }
    }

    if (!state.permissionGranted) {
        PermissionScreen(onPermissionResult = vm::recheckPermission)
        return
    }

    BackHandler(enabled = backStack.size > 1) { vm.back() }

    when (backStack.last()) {
        Screen.Main -> MainScreen(state = state, vm = vm, snackbarHostState = snackbarHostState)
        is Screen.Detail -> EventDetailScreen(vm = vm, snackbarHostState = snackbarHostState)
        Screen.Editor -> EventEditorScreen(vm = vm, snackbarHostState = snackbarHostState)
        Screen.Diagnostics -> DiagnosticsScreen(vm = vm)
    }
}
