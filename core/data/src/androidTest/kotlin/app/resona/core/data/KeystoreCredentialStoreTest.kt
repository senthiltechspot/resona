package app.resona.core.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KeystoreCredentialStoreTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before fun clear() {
        context.getSharedPreferences(KeystoreCredentialStore.FILE_NAME, android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test fun secretRoundTripsWithoutPlaintextPersistence() {
        val store = KeystoreCredentialStore(context)
        store.put("account", "very-secret-password")
        assertEquals("very-secret-password", store.get("account"))
        val raw = context.getSharedPreferences(KeystoreCredentialStore.FILE_NAME, android.content.Context.MODE_PRIVATE)
            .getString("account", "").orEmpty()
        assertFalse(raw.contains("very-secret-password"))
        store.remove("account")
        assertNull(store.get("account"))
    }
}
