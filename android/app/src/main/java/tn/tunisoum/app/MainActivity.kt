package tn.tunisoum.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import dagger.hilt.android.AndroidEntryPoint
import tn.tunisoum.app.data.LiveSync
import tn.tunisoum.app.data.Notifications
import tn.tunisoum.app.ui.AppRoot
import tn.tunisoum.app.ui.AppViewModel
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    private val vm: AppViewModel by viewModels()
    @Inject lateinit var live: LiveSync

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { vm.settings.value == null }
        enableEdgeToEdge()
        vm.start(when (resources.configuration.locales[0].language) { "ar" -> "ar"; "en" -> "en"; else -> "fr" })
        if (savedInstanceState == null) vm.route.value = Notifications.route(intent.getStringExtra(Notifications.ROUTE))
        setContent { AppRoot(vm) }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); Notifications.route(intent.getStringExtra(Notifications.ROUTE))?.let { vm.route.value = it } }
    override fun onStart() { super.onStart(); Notifications.foreground = true; Notifications.clear(this); live.start() }
    // Un changement de langue ou une rotation recrée l'écran : la connexion en direct continue.
    override fun onStop() { super.onStop(); if (!isChangingConfigurations) { Notifications.foreground = false; live.stop() } }
}
