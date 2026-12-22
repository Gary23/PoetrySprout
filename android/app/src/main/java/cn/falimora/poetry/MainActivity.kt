package cn.falimora.poetry

import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import cn.falimora.poetry.ui.PoetryRootScreen
import cn.falimora.poetry.ui.PoetryViewModel
import cn.falimora.poetry.ui.theme.PoetrySproutTheme

class MainActivity : ComponentActivity() {
    private val viewModel: PoetryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 双重保险强制锁定横屏（允许平板正反横屏自动适配，彻底禁止切竖屏）
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

        setContent {
            PoetrySproutTheme {
                PoetryRootScreen(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onAppResumed()
    }

    override fun onStop() {
        viewModel.onAppBackgrounded()
        super.onStop()
    }
}
