package com.lattice.debug

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.Log
import android.widget.Toast
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.closeAndReset
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.time.AppClock
import com.lattice.core.sample.SampleDataResult
import com.lattice.core.sample.seedSampleData
import com.lattice.restartProcess
import java.io.ByteArrayOutputStream
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.dsl.module

/** Debug builds: the sample-data hook. */
val debugModules: List<Module> = listOf(
    module {
        single<SampleDataHook> { AndroidSampleDataHook(androidContext(), get(), get(), get()) }
    },
)

private class AndroidSampleDataHook(
    private val app: Context,
    private val db: LatticeDatabase,
    private val photoStore: PhotoStore,
    private val clock: AppClock,
) : SampleDataHook {
    /** Outlives any activity: the seed, its toast and the restart all happen here. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun start(days: Int) {
        scope.launch {
            val outcome = seed(days)
            withContext(Dispatchers.Main) { Toast.makeText(app, outcome.message, Toast.LENGTH_LONG).show() }
            if (outcome.added) {
                delay(1500) // long enough to read the toast
                LatticeDatabase.closeAndReset()
                restartProcess(app)
            }
        }
    }

    private suspend fun seed(days: Int): Outcome =
        try {
            when (val r = seedSampleData(db, photoStore, clock.now(), clock.timeZone(), ::drawPhoto, days = days)) {
                is SampleDataResult.Added -> {
                    Log.i(TAG, "sample data: ${r.entries} entries, ${r.checkIns} check-ins, ${r.people} people, ${r.photos} photos")
                    Outcome("Sample data added: ${r.entries} entries, ${r.checkIns} check-ins", added = true)
                }

                SampleDataResult.Refused ->
                    Outcome("Sample data needs an empty journal: clear the app's data first", added = false)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "sample data failed: ${e::class.simpleName}")
            Outcome("Sample data failed: clear the app's data, then try again", added = false)
        }

    private data class Outcome(val message: String, val added: Boolean)

    private companion object {
        const val TAG = "SampleData"
    }
}

/** A made-up 1600x1200 picture: a diagonal gradient and a few circles, all chosen from [index]. */
private fun drawPhoto(index: Int): ByteArray {
    val random = Random(index)
    val bitmap = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888)
    try {
        val canvas = Canvas(bitmap)
        fun color() = Color.HSVToColor(floatArrayOf(random.nextFloat() * 360f, 0.35f + random.nextFloat() * 0.4f, 0.55f + random.nextFloat() * 0.4f))
        val background = Paint().apply {
            shader = LinearGradient(0f, 0f, 1600f, 1200f, color(), color(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, 1600f, 1200f, background)
        val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(3 + random.nextInt(4)) {
            dot.color = color()
            dot.alpha = 150 + random.nextInt(100)
            canvas.drawCircle(random.nextFloat() * 1600f, random.nextFloat() * 1200f, 80f + random.nextFloat() * 260f, dot)
        }
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
            out.toByteArray()
        }
    } finally {
        bitmap.recycle()
    }
}
