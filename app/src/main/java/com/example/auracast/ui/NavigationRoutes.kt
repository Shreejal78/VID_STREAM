package com.example.auracast.ui

import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.serialization.Serializable

@Serializable
sealed interface AuraCastRoute {
    @Serializable data object Home : AuraCastRoute
    @Serializable data object Connect : AuraCastRoute
    @Serializable data object Devices : AuraCastRoute
    @Serializable data object Settings : AuraCastRoute
    @Serializable data object Diagnostics : AuraCastRoute
}

data class NavDestinationItem(
    val route: AuraCastRoute,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)
