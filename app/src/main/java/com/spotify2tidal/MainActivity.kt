package com.spotify2tidal

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        val spotifyUrl = extractSpotifyUrl(intent)

        if (spotifyUrl != null) {
            convertAndOpenTidal(spotifyUrl)
        } else {
            showMainUI()
        }
    }

    private fun extractSpotifyUrl(intent: Intent): String? {
        return when (intent.action) {
            Intent.ACTION_VIEW -> {
                intent.data?.toString()
            }
            Intent.ACTION_SEND -> {
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                extractSpotifyUrlFromText(sharedText)
            }
            else -> null
        }
    }

    private fun extractSpotifyUrlFromText(text: String?): String? {
        if (text == null) return null

        val patterns = listOf(
            Regex("""https?://open\.spotify\.com/[a-z]+/[a-zA-Z0-9]+[^\s]*"""),
            Regex("""https?://spotify\.link/[a-zA-Z0-9]+[^\s]*"""),
            Regex("""spotify:[a-z]+:[a-zA-Z0-9]+""")
        )

        for (pattern in patterns) {
            val match = pattern.find(text)
            if (match != null) {
                return match.value
            }
        }
        return null
    }

    private fun convertAndOpenTidal(spotifyUrl: String) {
        showMessage("Converting to Tidal...")

        lifecycleScope.launch {
            try {
                val tidalUrl = fetchTidalUrl(spotifyUrl)

                if (tidalUrl != null) {
                    openTidal(tidalUrl)
                } else {
                    showMessage("Could not find this song on Tidal")
                    showMainUI()
                }
            } catch (e: Exception) {
                showMessage("Error: ${e.message}")
                showMainUI()
            }
        }
    }

    private suspend fun fetchTidalUrl(spotifyUrl: String): String? = withContext(Dispatchers.IO) {
        val encodedUrl = URLEncoder.encode(spotifyUrl, "UTF-8")
        val apiUrl = "https://api.song.link/v1-alpha.1/links?url=$encodedUrl&songIfSingle=true"

        val connection = URL(apiUrl).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 10000
        connection.readTimeout = 10000

        try {
            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                val response = connection.inputStream.bufferedReader().readText()
                parseTidalUrl(response)
            } else {
                null
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun parseTidalUrl(jsonResponse: String): String? {
        val json = JSONObject(jsonResponse)
        val linksByPlatform = json.optJSONObject("linksByPlatform") ?: return null
        val tidal = linksByPlatform.optJSONObject("tidal") ?: return null

        return tidal.optString("nativeAppUriMobile").takeIf { it.isNotEmpty() }
            ?: tidal.optString("url").takeIf { it.isNotEmpty() }
    }

    private fun openTidal(tidalUrl: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(tidalUrl)).apply {
            setPackage("com.aspiro.tidal")
        }

        try {
            startActivity(intent)
            finish()
        } catch (e: Exception) {
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(tidalUrl))
            try {
                startActivity(webIntent)
                finish()
            } catch (e2: Exception) {
                showMessage("Could not open Tidal")
                showMainUI()
            }
        }
    }

    private fun showMessage(message: String) {
        runOnUiThread {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showMainUI() {
        setContentView(R.layout.activity_main)

        findViewById<Button>(R.id.setupButton)?.setOnClickListener {
            openAppLinkSettings()
        }
    }

    private fun openAppLinkSettings() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Android 12+ has a dedicated app links settings page
            Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, Uri.parse("package:$packageName"))
        } else {
            // Older versions use app details
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        }
        startActivity(intent)
    }
}
