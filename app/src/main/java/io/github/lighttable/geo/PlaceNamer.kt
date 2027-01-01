package io.github.lighttable.geo

import android.content.Context
import android.location.Address
import android.location.Geocoder
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * 場所の名前（市区町村）を、端末の Geocoder で引く（SPEC 8.7。地図から開いた写真一覧の見出し）。
 * Geocoder はネットにつないで調べるので、つながらない・端末が持っていない・時間がかかるときは null（見出しは緯度・経度にする）
 */
class PlaceNamer(context: Context) {
    private val app = context.applicationContext

    suspend fun name(lat: Double, lon: Double): String? {
        if (!Geocoder.isPresent()) return null
        val address = withTimeoutOrNull(TIMEOUT_MS) {
            suspendCancellableCoroutine<Address?> { cont ->
                val listener = object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) {
                        if (cont.isActive) cont.resume(addresses.firstOrNull())
                    }

                    override fun onError(errorMessage: String?) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
                runCatching { Geocoder(app).getFromLocation(lat, lon, 1, listener) }.onFailure { if (cont.isActive) cont.resume(null) }
            }
        } ?: return null
        // 市区町村。区のある市では区（locality）、ないときは郡や市（subAdminArea）
        return (address.locality ?: address.subAdminArea)?.trim()?.takeIf { it.isNotEmpty() }
    }

    private companion object {
        const val TIMEOUT_MS = 8_000L
    }
}
