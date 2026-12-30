package io.github.serogee.signal.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.ThresholdValidator
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.TimeZone

/**
 * Pictures of the screens, in the size of docs/design. A test fails when a picture differs from the one in
 * src/test/screenshots. "npm run app:pictures" takes them again after a change that was approved.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xhdpi")
abstract class Screenshots {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    init {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Manila"))
    }

    fun show(content: @Composable () -> Unit) = compose.setContent {
        CompositionLocalProvider(LocalBacktestWrDispatcher provides Dispatchers.Unconfined) {
            AppFrame(content)
        }
    }

    @OptIn(ExperimentalRoborazziApi::class)
    fun compare(name: String) = compose.onRoot().captureRoboImage(
        "src/test/screenshots/$name.png",
        // Windows and Linux smooth the edges of letters a little differently.
        RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(resultValidator = ThresholdValidator(0.005f))),
    )
}
