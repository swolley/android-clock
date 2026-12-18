package it.sveglialuoghi

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import it.sveglialuoghi.ui.AppNavigation
import it.sveglialuoghi.ui.theme.SvegliaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SvegliaTheme { AppNavigation() }
        }
    }
}
