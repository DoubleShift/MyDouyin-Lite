package dev.atomcode.mydouyinlite

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import dev.atomcode.mydouyinlite.core.CoreManager
import dev.atomcode.mydouyinlite.data.CoreRepository
import dev.atomcode.mydouyinlite.ui.MainShell
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val repo by lazy { CoreRepository() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        lifecycleScope.launch {
            CoreManager.ensureStarted(applicationContext)
        }

        setContent {
            MainShell(repo = repo)
        }
    }

    override fun onDestroy() {
        if (isFinishing) {
            CoreManager.shutdown()
        }
        super.onDestroy()
    }
}