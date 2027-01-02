package com.directgames

import androidx.test.core.app.ApplicationProvider
import com.directgames.core.Paths
import com.directgames.stores.Shelf
import com.directgames.stores.SteamAccounts
import com.directgames.stores.StoreId
import com.directgames.stores.StoreProblem
import com.directgames.stores.Vault
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The lists of Steam's accounts stay with their own account, also when a switch crosses a refresh on its way. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SteamAccountsTest {
    private val stores get() = File(Paths.files, "stores")
    private fun games(name: String) = File(stores, name)
    private fun titles(name: String) = org.json.JSONArray(games(name).readText()).let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("title") } }

    private lateinit var kept: () -> JSONObject
    private lateinit var swap: (JSONObject) -> JSONObject?
    private lateinit var saved: Vault
    private lateinit var named: Vault
    private lateinit var fetch: (com.directgames.stores.Store) -> List<com.directgames.stores.Owned>
    private lateinit var name: (StoreId) -> String?
    private var current = JSONObject()

    @Before fun start() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        app.applicationInfo.nativeLibraryDir = "/tmp"
        Paths.init(app)
        stores.deleteRecursively(); stores.mkdirs()
        Shelf.accounts.clear(); Shelf.owned.clear(); Shelf.problems.clear(); Shelf.reading.clear()
        kept = SteamAccounts.kept; swap = SteamAccounts.swap; saved = SteamAccounts.saved; named = SteamAccounts.named
        fetch = Shelf.fetch; name = Shelf.name
        val plain = object : Vault.Seal { override fun close(open: ByteArray) = open; override fun open(closed: ByteArray) = closed }
        SteamAccounts.saved = Vault("steam-accounts-test", plain).apply {
            write(JSONObject("""{"1":{"id":"1","token":"a","persona":"First"},"2":{"id":"2","token":"b","persona":"Second"}}"""))
        }
        SteamAccounts.named = Vault("steam-goldberg-test", plain).apply { write(JSONObject()) }
        current = JSONObject("""{"id":"1","token":"a","persona":"First"}""")
        SteamAccounts.kept = { JSONObject(current.toString()) }
        SteamAccounts.swap = { val old = current; current = it; old }
        Shelf.name = { if (current.optString("token").isEmpty()) null else current.optString("persona").ifEmpty { null } }
        games("steam-games.json").writeText("""[{"app":"10","title":"Alpha"}]""")
        games("steam-games-2.json").writeText("""[{"app":"20","title":"Beta"}]""")
        Shelf.accounts[StoreId.STEAM] = "First"
        Shelf.owned[StoreId.STEAM] = listOf(owned("10", "Alpha"))
        Shelf.fetch = { listOf(owned("10", "Alpha")) }
    }

    @After fun end() {
        SteamAccounts.kept = kept; SteamAccounts.swap = swap; SteamAccounts.saved = saved; SteamAccounts.named = named
        Shelf.fetch = fetch; Shelf.name = name
        Shelf.accounts.clear(); Shelf.owned.clear(); Shelf.problems.clear(); Shelf.reading.clear()
        stores.deleteRecursively()
    }

    private fun owned(app: String, title: String) = com.directgames.stores.Owned(StoreId.STEAM, JSONObject().put("app", app).put("title", title))

    @Test fun `a refresh keeps the list under the account it was read for`() {
        Shelf.refresh(StoreId.STEAM)
        assertEquals(listOf("Alpha"), titles("steam-games.json"))
        assertEquals(listOf("Alpha"), titles("steam-games-1.json"))
        assertEquals(listOf("Alpha"), Shelf.owned[StoreId.STEAM]?.map { it.title })
    }

    @Test fun `a list that comes after the switch belongs to the account it was read for`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        Shelf.fetch = { entered.countDown(); assertTrue(release.await(5, TimeUnit.SECONDS)); listOf(owned("10", "Alpha")) }
        val t = Thread { Shelf.refresh(StoreId.STEAM) }.apply { start() }
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        SteamAccounts.use("2")
        assertEquals(listOf("Beta"), Shelf.owned[StoreId.STEAM]?.map { it.title })
        release.countDown(); t.join(5000)
        // The old list was not written into the new account's place.
        assertEquals(listOf("Beta"), Shelf.owned[StoreId.STEAM]?.map { it.title })
        assertEquals(listOf("Beta"), titles("steam-games.json"))
        assertEquals(listOf("Alpha"), titles("steam-games-1.json"))
        assertEquals(listOf("Beta"), titles("steam-games-2.json"))
        // And back: each one has its own.
        SteamAccounts.use("1")
        assertEquals(listOf("Alpha"), Shelf.owned[StoreId.STEAM]?.map { it.title })
        assertEquals(listOf("Alpha"), titles("steam-games.json"))
    }

    @Test fun `a failure from the account that went does not mark the one in use`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        Shelf.fetch = { entered.countDown(); assertTrue(release.await(5, TimeUnit.SECONDS)); throw StoreProblem("Steam wants a pause. Try again in a few minutes") }
        val t = Thread { Shelf.refresh(StoreId.STEAM) }.apply { start() }
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        SteamAccounts.use("2")
        release.countDown(); t.join(5000)
        assertEquals(null, Shelf.problems[StoreId.STEAM])
        assertEquals(listOf("Beta"), Shelf.owned[StoreId.STEAM]?.map { it.title })
    }
}
