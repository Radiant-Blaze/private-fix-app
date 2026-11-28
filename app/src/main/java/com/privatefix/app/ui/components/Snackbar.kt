package com.privatefix.app.ui.components

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Single app-wide Snackbar host, provided by the root Scaffold. Screens post through this
 * instead of creating their own hosts or falling back to Toasts.
 */
val LocalSnackbarHostState = staticCompositionLocalOf<SnackbarHostState?> { null }
