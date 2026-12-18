package it.sveglialuoghi

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import it.sveglialuoghi.ui.theme.SvegliaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SvegliaTheme {
                Text(stringResource(R.string.app_name))
            }
        }
    }
}
