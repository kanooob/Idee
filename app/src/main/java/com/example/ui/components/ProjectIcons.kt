package com.example.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.ui.graphics.vector.ImageVector

data class ProjectIconOption(
    val key: String,
    val label: String,
    val icon: ImageVector,
)

object ProjectIcons {
    val options: List<ProjectIconOption> = listOf(
        ProjectIconOption("", "Dossier", Icons.Rounded.FolderSpecial),
        ProjectIconOption("idea", "Idée", Icons.Outlined.Lightbulb),
        ProjectIconOption("work", "Travail", Icons.Outlined.WorkOutline),
        ProjectIconOption("book", "Lecture", Icons.Outlined.Book),
        ProjectIconOption("star", "Favori", Icons.Outlined.StarOutline),
        ProjectIconOption("heart", "Perso", Icons.Outlined.FavoriteBorder),
        ProjectIconOption("code", "Code", Icons.Outlined.Code),
        ProjectIconOption("home", "Maison", Icons.Outlined.Home),
        ProjectIconOption("shop", "Achats", Icons.Outlined.ShoppingCart),
        ProjectIconOption("travel", "Voyage", Icons.Outlined.Flight),
        ProjectIconOption("music", "Musique", Icons.Outlined.MusicNote),
        ProjectIconOption("sport", "Sport", Icons.Outlined.FitnessCenter),
        ProjectIconOption("school", "Études", Icons.Outlined.School),
        ProjectIconOption("art", "Créatif", Icons.Outlined.Palette),
        ProjectIconOption("food", "Cuisine", Icons.Outlined.Restaurant),
        ProjectIconOption("build", "Atelier", Icons.Outlined.Build),
        ProjectIconOption("rocket", "Projet", Icons.Outlined.RocketLaunch),
        ProjectIconOption("calendar", "Agenda", Icons.Outlined.Event),
    )

    private val iconMap: Map<String, ImageVector> = options.associate { it.key to it.icon }

    fun resolve(iconKey: String, isDefaultOther: Boolean): ImageVector {
        if (iconKey.isBlank()) {
            return if (isDefaultOther) Icons.Outlined.Folder else Icons.Rounded.FolderSpecial
        }
        return iconMap[iconKey]
            ?: if (isDefaultOther) Icons.Outlined.Folder else Icons.Rounded.FolderSpecial
    }
}
