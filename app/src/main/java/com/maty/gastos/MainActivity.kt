package com.maty.gastos

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.maty.gastos.ui.GastosRoot
import com.maty.gastos.ui.GastosTheme
import com.maty.gastos.ui.GastosViewModel
import com.maty.gastos.ui.Screen

class MainActivity : ComponentActivity() {
    private val vm: GastosViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent)
        setContent {
            GastosTheme {
                GastosRoot(vm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        vm.onResume()
    }

    /** El widget y el acceso directo del ícono abren la carga rápida. */
    private fun handle(intent: Intent?) {
        if (intent?.action == ACTION_QUICK_ADD) vm.open(Screen.Quick)
    }

    companion object {
        const val ACTION_QUICK_ADD = "com.maty.gastos.action.QUICK_ADD"
    }
}
