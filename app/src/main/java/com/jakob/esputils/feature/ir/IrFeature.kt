package com.jakob.esputils.feature.ir

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.jakob.esputils.AppContainer
import com.jakob.esputils.R
import com.jakob.esputils.device.Device
import com.jakob.esputils.feature.Feature
import com.jakob.esputils.ui.components.Icons

object IrFeature : Feature {
    override val route = "ir"
    override val title = R.string.ir_title
    override val icon get() = Icons.Remote
    override val capability = "ir.tx"

    @Composable
    override fun status(device: Device): String {
        val remotes by device.remotes.remotes.collectAsStateWithLifecycle()
        val count = remotes.orEmpty().size
        return if (count == 0) stringResource(R.string.ir_status_empty) else pluralStringResource(R.plurals.ir_status_remotes, count, count)
    }

    override fun NavGraphBuilder.screens(nav: NavController, app: AppContainer) {
        val back: () -> Unit = { nav.popBackStack() }

        /** After adding a remote, "back" leads to the list and not through the steps before. */
        fun openSaved(remote: Remote) = nav.navigate("ir/remote/${remote.id}") { popUpTo("ir") }
        fun preview(remote: DbRemote) =
            nav.navigate("ir/preview/${remote.category.id}/${Uri.encode(remote.file)}/${Uri.encode(remote.model)}")

        composable("ir") {
            RemotesScreen(
                app, back,
                onOpen = { nav.navigate("ir/remote/${it.id}") },
                onDatabase = { nav.navigate("ir/database") },
                onSearch = { nav.navigate("ir/search") },
                onLearn = { nav.navigate("ir/learn") },
                onImported = ::openSaved,
            )
        }
        composable("ir/remote/{id}") { entry -> SavedRemoteScreen(app, entry.arguments?.getString("id").orEmpty(), back) }
        composable("ir/preview/{category}/{file}/{model}") { entry ->
            val args = entry.arguments
            PreviewScreen(
                app, RemoteCategory.of(args?.getString("category")), args?.getString("file").orEmpty(), args?.getString("model").orEmpty(),
                back, ::openSaved,
            )
        }
        composable("ir/database") { DatabaseScreen(app, back, ::preview) }
        composable("ir/search") { CodeSearchScreen(app, back, ::preview) }
        composable("ir/learn") { LearnScreen(app, back, ::openSaved) }
    }
}
