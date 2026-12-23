package com.jakob.esputils

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.jakob.esputils.ui.AppRoot

class MainActivity : ComponentActivity() {
    private val app get() = (application as EspUtilsApp).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContent { AppRoot(app) }
    }

    override fun onStart() {
        super.onStart()
        app.session.setVisible(true)
    }

    override fun onStop() {
        super.onStop()
        app.input.releaseAll()
        app.session.setVisible(false)
    }
}
