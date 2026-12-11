package com.maty.gastos

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.maty.gastos.ui.GastosRoot
import com.maty.gastos.ui.GastosTheme
import com.maty.gastos.ui.GastosViewModel

class MainActivity : ComponentActivity() {
    private val vm: GastosViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            GastosTheme {
                GastosRoot(vm)
            }
        }
    }
}
