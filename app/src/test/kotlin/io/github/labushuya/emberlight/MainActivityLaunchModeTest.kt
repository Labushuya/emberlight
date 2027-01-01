package io.github.labushuya.emberlight

import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Ein erneuter Start über den Launcher legt keine zweite Instanz über die vorhandene. */
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class)
class MainActivityLaunchModeTest {
    @Test
    fun aSecondLaunchReusesTheActivityOnTop() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val info = context.packageManager.getActivityInfo(ComponentName(context, MainActivity::class.java), 0)

        assertEquals(ActivityInfo.LAUNCH_SINGLE_TOP, info.launchMode)
    }
}
