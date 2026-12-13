package ru.myfit

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import ru.myfit.ui.MyFitTheme

/** Single-Activity (заморожено ТЗ §3.2): вся навигация — состояние в Compose. */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as MyFitApp).container
        setContent {
            MyFitTheme {
                MainScreen(container)
            }
        }
    }
}
