package app.solina.refuge.core.storage

import app.solina.refuge.core.Base32
import app.solina.refuge.core.crypto.randomBytes
import app.solina.refuge.core.security.VaultSession
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** ذخیرهٔ آزمایشی در حافظه؛ برای پیوست، در AttachmentsTest باز شده است (open). */
open class FakeStore : ItemStore {
    val items = LinkedHashMap<String, StoredItem>()
    val hist = ArrayList<StoredHistory>()
    private val dues = LinkedHashMap<String, TaskDueMeta>()
    override suspend fun all(vaultId: String) = items.values.filter { it.vaultId == vaultId }
    override suspend fun get(id: String, vaultId: String) = items[id]?.takeIf { it.vaultId == vaultId }
    override suspend fun save(item: StoredItem, archivedPrevious: StoredHistory?, keepHistory: Int) {
        if (archivedPrevious != null) {
            hist.add(archivedPrevious)
            val mine = hist.filter { it.itemId == item.id && it.vaultId == item.vaultId }.sortedByDescending { it.rev }
            hist.removeAll(mine.drop(keepHistory).toSet())
        }
        items[item.id] = item
    }
    override suspend fun delete(id: String, deletedAt: Long, newRev: Long, archivedPrevious: StoredHistory?, vaultId: String) {
        if (archivedPrevious != null) {
            hist.add(archivedPrevious)
            val mine = hist.filter { it.itemId == id && it.vaultId == vaultId }.sortedByDescending { it.rev }
            hist.removeAll(mine.drop(VaultRepository.MAX_HISTORY).toSet())
        }
        items[id] = StoredItem(id, newRev, deletedAt, deletedAt, ByteArray(0), ByteArray(0), vaultId)
    }
    override suspend fun purge(id: String, vaultId: String) {
        hist.removeAll { it.itemId == id && it.vaultId == vaultId }
        if (items[id]?.vaultId == vaultId) items.remove(id)
    }
    override suspend fun history(itemId: String, vaultId: String) = hist.filter { it.itemId == itemId && it.vaultId == vaultId }.sortedByDescending { it.rev }
    override suspend fun wipeAll() { items.clear(); hist.clear(); dues.clear() }
    override suspend fun wipeVault(vaultId: String) {
        items.entries.removeAll { it.value.vaultId == vaultId }
        hist.removeAll { it.vaultId == vaultId }
        dues.keys.removeAll { it.startsWith("$vaultId|") }
    }
    override suspend fun saveTaskDue(id: String, dueAt: Long, notifiedAt: Long, vaultId: String, kind: String) {
        dues["$vaultId|$id"] = TaskDueMeta(id, dueAt, notifiedAt, kind)
    }
    override suspend fun deleteTaskDue(id: String, vaultId: String) {
        dues.remove("$vaultId|$id")
    }
    override suspend fun allTaskDues(vaultId: String): List<TaskDueMeta> =
        dues.filterKeys { it.startsWith("$vaultId|") }.values.toList()
}

class RepositoryTest {
    private var t = 1_000L
    private fun unlockedSession() = VaultSession().also { it.unlock(randomBytes(32)) }
    private fun repo(store: FakeStore = FakeStore(), session: VaultSession = unlockedSession()): VaultRepository {
        var n = 0
        return VaultRepository(store, session, clock = { t += 10; t }, newId = { "id${++n}" })
    }
    private fun login(title: String, pw: String = "Tr0ub4dor&3-horse-battery") =
        ItemPayload(title = title, username = "u", password = pw)

    @Test fun addAndReload() = runBlocking {
        val store = FakeStore(); val session = unlockedSession()
        repo(store, session).add(login("GitHub"))
        val r2 = repo(store, session)
        r2.load()
        assertEquals("GitHub", r2.items.value.single().payload.title)
        assertEquals("u", r2.items.value.single().payload.username)
    }

    @Test fun nothingPlaintextInStore() = runBlocking {
        val store = FakeStore(); val r = repo(store)
        r.add(login("SecretTitleXYZ", "SuperSecretPw123!"))
        val row = store.items.values.single()
        val raw = String(row.blob, Charsets.ISO_8859_1) + String(row.wrappedItemKey, Charsets.ISO_8859_1)
        assertFalse(raw.contains("SecretTitleXYZ")); assertFalse(raw.contains("SuperSecretPw123"))
    }

    @Test fun lockedThrows() = runBlocking {
        val session = unlockedSession(); val r = repo(session = session)
        session.lock()
        try { r.add(login("x")); fail() } catch (e: VaultLockedException) { }
        try { r.load(); fail() } catch (e: VaultLockedException) { }
    }

    @Test fun wrongKeyCountsUnreadable() = runBlocking {
        val store = FakeStore()
        repo(store).add(login("a"))
        val other = repo(store, unlockedSession())
        other.load()
        assertTrue(other.items.value.isEmpty()); assertEquals(1, other.unreadable.value)
    }

    @Test fun tamperedRowIsSkipped() = runBlocking {
        val store = FakeStore(); val session = unlockedSession()
        val r = repo(store, session); r.add(login("a")); r.add(login("b"))
        val row = store.items["id1"]!!
        row.blob[row.blob.size - 1] = (row.blob.last().toInt() xor 1).toByte()
        val r2 = repo(store, session); r2.load()
        assertEquals(1, r2.items.value.size); assertEquals(1, r2.unreadable.value)
    }

    @Test fun swappingBlobsBetweenItemsFails() = runBlocking {
        val store = FakeStore(); val session = unlockedSession()
        val r = repo(store, session); r.add(login("a")); r.add(login("b"))
        val a = store.items["id1"]!!; val b = store.items["id2"]!!
        store.items["id1"] = StoredItem("id1", a.rev, a.updatedAt, null, b.wrappedItemKey, b.blob)
        val r2 = repo(store, session); r2.load()
        assertEquals(1, r2.unreadable.value)
    }

    @Test fun rollbackToOldRevFails() = runBlocking {
        val store = FakeStore(); val session = unlockedSession()
        val r = repo(store, session)
        val item = r.add(login("a")); r.update(item.id, login("a2"))
        val old = store.hist.single()
        val cur = store.items[item.id]!!
        store.items[item.id] = StoredItem(item.id, cur.rev, cur.updatedAt, null, old.wrappedItemKey, old.blob)
        val r2 = repo(store, session); r2.load()
        assertEquals(1, r2.unreadable.value)
    }

    @Test fun updateBumpsRevAndKeepsHistory() = runBlocking {
        val store = FakeStore(); val r = repo(store)
        val item = r.add(login("a", "old-password-1!"))
        val u = r.update(item.id, login("a", "new-password-2!"))
        assertEquals(2L, u.rev)
        val h = r.history(item.id)
        assertEquals(1, h.size); assertEquals("old-password-1!", h[0].payload.password)
        assertEquals(item.payload.createdAt, u.payload.createdAt)
    }

    @Test fun unchangedUpdateIsNoop() = runBlocking {
        val store = FakeStore(); val r = repo(store)
        val item = r.add(login("a"))
        val u = r.update(item.id, item.payload)
        assertEquals(1L, u.rev); assertTrue(store.hist.isEmpty())
    }

    @Test fun historyCappedAndRestore() = runBlocking {
        val store = FakeStore(); val r = repo(store)
        val item = r.add(login("a", "pw-0-xxxxxxxx"))
        for (i in 1..15) r.update(item.id, login("a", "pw-$i-xxxxxxxx"))
        val h = r.history(item.id)
        assertEquals(VaultRepository.MAX_HISTORY, h.size)
        assertEquals("pw-14-xxxxxxxx", h.first().payload.password)
        val restored = r.restore(item.id, h.last())
        assertEquals(h.last().payload.password, restored.payload.password)
        assertEquals(17L, restored.rev)
    }

    @Test fun duplicateCopiesPayloadWithNewId() = runBlocking {
        val store = FakeStore(); val r = repo(store)
        val item = r.add(login("GitHub"))
        val copy = r.duplicate(item.id)!!
        assertTrue(copy.id != item.id)
        assertEquals(1L, copy.rev)
        assertEquals("GitHub (کپی)", copy.payload.title)
        assertEquals(item.payload.password, copy.payload.password)
        assertEquals(item.payload.username, copy.payload.username)
        assertEquals(2, r.items.value.size)
        assertNull(r.duplicate("no-such-id"))
    }

    @Test fun deleteLeavesTombstoneWithoutDataButKeepsLastVersionForTrash() = runBlocking {
        val store = FakeStore(); val session = unlockedSession(); val r = repo(store, session)
        val item = r.add(login("a")); r.update(item.id, login("b"))
        r.delete(item.id)
        assertTrue(r.items.value.isEmpty())
        val row = store.items[item.id]!!
        assertTrue(row.deletedAt != null); assertEquals(0, row.blob.size)
        // نسخهٔ فعلی (b) برای بازگردانی از سطل زباله در تاریخچه می‌ماند؛ blob خود tombstone خالی است.
        // تاریخچه دو ورودی دارد: نسخهٔ «a» (بایگانی‌شده موقع ویرایش) و نسخهٔ «b» (بایگانی‌شده موقع حذف).
        assertEquals(2, store.hist.size)
        assertEquals("b", r.history(item.id).first().payload.title)
        val r2 = repo(store, session); r2.load()
        assertEquals(0, r2.unreadable.value)
    }

    @Test fun importSkipsDuplicatesAndKeepsDates() = runBlocking {
        val store = FakeStore(); val session = unlockedSession(); val r = repo(store, session)
        r.add(login("A", "pw-a-xxxxxxxx"))
        val dup = login("A", "pw-a-xxxxxxxx")
        val fresh = login("B", "pw-b-xxxxxxxx").copy(createdAt = 111, editedAt = 222)
        val stats = r.importItems(listOf(dup, fresh, fresh))
        assertEquals(1, stats.added); assertEquals(2, stats.skipped)
        assertEquals(111L, r.items.value.first { it.payload.title == "B" }.payload.createdAt)
        val r2 = repo(store, session); r2.load()
        assertEquals(2, r2.items.value.size)
    }

    @Test fun noteDueSyncedWithKindNoteAndTaskWithKindTask() = runBlocking {
        val store = FakeStore(); val r = repo(store)
        val note = r.add(ItemPayload(kind = ItemKind.QuickNote, title = "یادداشت", body = "متن", dueAt = 5_000L))
        val task = r.add(ItemPayload(kind = ItemKind.Task, title = "کار", dueAt = 6_000L))
        val login = r.add(login("ورود"))
        val dues = store.allTaskDues().associateBy { it.id }
        assertEquals("note", dues[note.id]?.kind)
        assertEquals(5_000L, dues[note.id]?.dueAt)
        assertEquals("task", dues[task.id]?.kind)
        assertNull(dues[login.id])
        // علامت یادآوری نوع ردیف را حفظ می‌کند.
        r.markTaskNotified(note.id, 9_000L)
        assertEquals("note", store.allTaskDues().first { it.id == note.id }.kind)
        assertEquals(9_000L, store.allTaskDues().first { it.id == note.id }.notifiedAt)
        // بایگانی یادداشت یا انجام کار، ردیف موعد را پاک می‌کند.
        r.update(note.id, note.payload.copy(archived = true))
        assertNull(store.allTaskDues().firstOrNull { it.id == note.id })
        r.update(task.id, task.payload.copy(done = true))
        assertNull(store.allTaskDues().firstOrNull { it.id == task.id })
    }

    @Test fun loadReconcilesNoteDuesWithKind() = runBlocking {
        val store = FakeStore(); val session = unlockedSession()
        val r = repo(store, session)
        r.add(ItemPayload(kind = ItemKind.QuickNote, title = "یادداشت", body = "متن", dueAt = 7_000L))
        val r2 = repo(store, session)
        r2.load()
        val dues = store.allTaskDues()
        assertEquals(1, dues.size)
        assertEquals("note", dues.single().kind)
        assertEquals(7_000L, dues.single().dueAt)
    }

    @Test fun clearEmptiesMemory() = runBlocking {
        val r = repo(); r.add(login("a")); r.clear()
        assertTrue(r.items.value.isEmpty())
    }

    @Test fun payloadRoundTripIncludingUnicode() {
        val p = ItemPayload(ItemKind.Card, "کارت \"شخصی\"", "علی", "pw\n\u0000x", "x.ir", "یادداشت\nدو", "JBSWY3DP", true, "A", "6037", "12/30", "123", 5, 6)
        assertEquals(p, ItemPayload.fromBytes(p.toBytes()))
    }

    @Test fun analyzerFlags() {
        fun vi(id: String, pw: String, totp: String = "") = VaultItem(id, 1, ItemPayload(title = id, password = pw, totpSecret = totp))
        val strong = "kPq7vM#xR42wL!z9Hd"
        val rep = SecurityAnalyzer.analyze(listOf(vi("a", "123456"), vi("b", strong, "JBSWY3DP"), vi("c", strong), vi("d", "Zx9!qLm2#Wp8Rt5vB")))
        assertTrue(Flag.Weak in rep.flags["a"]!!)
        assertTrue(Flag.Reused in rep.flags["b"]!! && Flag.Reused in rep.flags["c"]!!)
        assertFalse(Flag.NoTwoFa in rep.flags["b"]!!)
        assertEquals(1, rep.weak); assertEquals(2, rep.reused)
        assertEquals(25, rep.score)
        assertEquals(100, SecurityAnalyzer.analyze(emptyList()).score)
    }

    @Test fun analyzerFlagsOldPasswordByEditedAt() {
        val now = 1_800_000_000_000L
        val year = SecurityAnalyzer.OLD_PASSWORD_MILLIS
        // رمزهای متفاوت برای هر ورودی تا پرچم «تکراری» در آزمون دخالت نکند.
        fun vi(id: String, pw: String, editedAt: Long) =
            VaultItem(id, 1, ItemPayload(title = id, password = pw, totpSecret = "JBSWY3DP", editedAt = editedAt))
        val rep = SecurityAnalyzer.analyze(
            listOf(
                vi("old", "kPq7vM#xR42wL!z9Hd", now - year - 1),
                vi("almost-old", "Zx9!qLm2#Wp8Rt5vB", now - year + 60_000L),
                vi("fresh", "Mn4@pQr7#Tv2Wx8yZ", now - 1_000L),
                vi("unknown-age", "Qw3!eR8\$tY2uI9oP5", 0L),
            ),
            now = now,
        )
        assertTrue(Flag.Old in rep.flags["old"].orEmpty())
        assertTrue(Flag.Old !in rep.flags.getOrDefault("almost-old", emptySet()))
        assertTrue("fresh" !in rep.flags)
        assertTrue("unknown-age" !in rep.flags)
        assertEquals(1, rep.oldPasswords)
        // رمز قدیمی فقط هشدار است و امتیاز را کم نمی‌کند.
        assertEquals(100, rep.score)
    }

    @Test fun base32() {
        assertArrayEquals("foobar".toByteArray(), Base32.decode("MZXW6YTBOI======"))
        assertArrayEquals("foob".toByteArray(), Base32.decode("mzxw 6yq-"))
        assertNull(Base32.decode("")); assertNull(Base32.decode("1!"))
    }

    @Test fun analyzerFlagsInsecureHttpAndPredictablePasswords() {
        val strong = "kPq7vM#xR42wL!z9Hd"
        val items = listOf(
            VaultItem("http1", 1, ItemPayload(title = "Bank", password = strong, website = "http://bank.example.com/login")),
            VaultItem("https1", 1, ItemPayload(title = "Safe", password = "Zx9!qLm2#Wp8Rt5vB", website = "https://safe.example.com")),
            VaultItem("local1", 1, ItemPayload(title = "Local", password = "Mn4@pQr7#Tv2Wx8yZ", website = "http://localhost:3000")),
            VaultItem("weak1", 1, ItemPayload(title = "Weak", password = "Password123!", website = "https://weak.example.com")),
        )
        val rep = SecurityAnalyzer.analyze(items)
        assertTrue(Flag.InsecureHttp in rep.flags["http1"].orEmpty())
        assertFalse(Flag.InsecureHttp in rep.flags["https1"].orEmpty())
        assertFalse(Flag.InsecureHttp in rep.flags["local1"].orEmpty())
        assertTrue(Flag.Weak in rep.flags["weak1"].orEmpty())
        assertEquals(1, rep.insecureHttp)
        assertEquals(1, rep.weak)
    }
}
