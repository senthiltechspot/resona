package app.resona

import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import coil.decode.DataSource
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkCacheTest {
    @Test fun rotatingAuthenticationReusesDiskArtworkAcrossLoaderInstances() = runBlocking {
        val application = ApplicationProvider.getApplicationContext<ResonaApplication>()
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        val server = MockWebServer().apply { useHttps(serverTls.sslSocketFactory(), false); start() }
        val client = OkHttpClient.Builder().sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager).build()
        val bytes = java.io.ByteArrayOutputStream().apply {
            Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, this)
        }.toByteArray()
        val disk = coil.disk.DiskCache.Builder().directory(java.io.File(application.cacheDir, "test-art-${System.nanoTime()}"))
            .maxSizeBytes(1024 * 1024).build()
        fun loader() = application.newImageLoader().newBuilder().okHttpClient(client).diskCache(disk).build()
        val firstLoader = loader()
        var secondLoader: coil.ImageLoader? = null
        try {
            server.enqueue(MockResponse().setHeader("Content-Type", "image/png").setHeader("Cache-Control", "no-store").setBody(Buffer().write(bytes)))
            val base = server.url("/rest/getCoverArt.view").toString()
            val first = firstLoader.execute(ImageRequest.Builder(application).data("$base?u=test&id=shared&t=first&s=one").build())
            assertTrue(first is SuccessResult)
            firstLoader.memoryCache?.clear()
            secondLoader = loader()
            val second = secondLoader.execute(ImageRequest.Builder(application).data("$base?s=two&t=second&id=shared&u=test").build())
            assertTrue(second is SuccessResult)
            assertEquals(DataSource.DISK, (second as SuccessResult).dataSource)
            assertEquals(1, server.requestCount)
        } finally {
            firstLoader.shutdown()
            secondLoader?.shutdown()
            disk.clear()
            server.shutdown()
        }
    }
}
