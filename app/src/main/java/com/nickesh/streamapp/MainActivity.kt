package com.nickesh.streamapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.nickesh.streamapp.data.HomeRepository
import com.nickesh.streamapp.data.ProviderCatalog
import com.nickesh.streamapp.data.TmdbClient
import com.nickesh.streamapp.data.XtreamClient
import com.nickesh.streamapp.home.HomeScreen
import com.nickesh.streamapp.home.HomeViewModel
import okhttp3.OkHttpClient

private const val DESIGN_WIDTH = 1920f

class MainActivity : ComponentActivity() {
    private val home: HomeViewModel by viewModels {
        viewModelFactory {
            initializer {
                val http = OkHttpClient()
                val tmdb = TmdbClient(http, BuildConfig.TMDB_KEY)
                val xtream = XtreamClient(
                    http, BuildConfig.XTREAM_HOST, BuildConfig.XTREAM_USER, BuildConfig.XTREAM_PASS,
                )
                val repository = HomeRepository(tmdb, ProviderCatalog(xtream, applicationContext.cacheDir))
                HomeViewModel(repository::load, tmdb::details)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            // The other screens do not exist yet, so opening, playing and the menu do nothing.
            DesignCanvas { HomeScreen(home, onOpenTitle = {}, onPlay = {}, onMenu = {}) }
        }
    }
}

/** Makes one dp one pixel of the 1920x1080 design, whatever density the TV reports. */
@Composable
private fun DesignCanvas(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = Density(constraints.maxWidth / DESIGN_WIDTH, LocalDensity.current.fontScale)
        CompositionLocalProvider(LocalDensity provides density, content = content)
    }
}
