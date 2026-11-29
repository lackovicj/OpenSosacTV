package io.github.lackovicj.opensosactv

import android.annotation.SuppressLint
import android.app.Application
import android.graphics.Bitmap
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.memory.MemoryCache
import io.github.lackovicj.opensosactv.api.Http
import io.github.lackovicj.opensosactv.data.AppModel
import io.github.lackovicj.opensosactv.ui.App
import io.github.lackovicj.opensosactv.ui.AppTheme

class OpenSosacApp : Application(), ImageLoaderFactory {
    val model: AppModel by lazy { AppModel(this) }

    /**
     * Obrázky pro slabé TV: RGB_565 (poloviční paměť, plakáty nemají
     * průhlednost), krátké prolnutí, sdílený HTTP klient.
     */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient(Http.client)
        .crossfade(180)
        .bitmapConfig(Bitmap.Config.RGB_565)
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.2).build() }
        .build()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val model = (application as OpenSosacApp).model
        setContent { AppTheme { App(model) } }
    }

    /**
     * Zpět na ovladači jde vždy rovnou do navigace aplikace. Compose by
     * první stisk jinak spotřeboval na zrušení fokusu a obrazovka by se
     * zavřela až na druhý.
     *
     * RestrictedApi je planý poplach: přepisujeme veřejnou metodu Activity,
     * androidx ji v ComponentActivity jen označuje jako interní.
     */
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
