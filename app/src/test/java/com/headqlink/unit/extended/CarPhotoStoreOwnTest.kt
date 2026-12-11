package com.headqlink.unit.extended

import android.graphics.Bitmap
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

/**
 * «Mía» (#155): la foto propia que manda Companion se marca como propia, y al quitarla en el móvil («clear») se borra;
 * una foto oficial no se borra con ese «clear».
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = android.app.Application::class, sdk = [33], manifest = Config.NONE)
class CarPhotoStoreOwnTest {
    private fun png(): ByteArray {
        val b = Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF3A7BD5.toInt()) }
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    @Test
    fun ownPhotoIsMarkedAndClearedButOfficialStays() {
        val ctx = RuntimeEnvironment.getApplication()
        CarPhotoStore.savePhoto(ctx, "T03", png(), own = true)
        assertTrue(CarPhotoStore.state(ctx).own)
        assertNotNull(CarPhotoStore.state(ctx).cloudPhoto)

        CarPhotoStore.clearOwn(ctx)
        assertFalse(CarPhotoStore.state(ctx).own)
        assertNull(CarPhotoStore.state(ctx).cloudPhoto)

        CarPhotoStore.savePhoto(ctx, "T03", png(), own = false)
        CarPhotoStore.clearOwn(ctx)
        assertNotNull("el «clear» no borra la foto oficial", CarPhotoStore.state(ctx).cloudPhoto)
        assertFalse(CarPhotoStore.state(ctx).own)
    }
}
