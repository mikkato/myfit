package ru.myfit.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Чистая логика панели «Синхронизация» (SYNC-DESIGN §5): видимость секций по
 * состояниям авторизации, строки статуса, доступность кнопок, тело/warn
 * диалога подтверждения pull. Никакого Compose — только функции из SyncScreen.kt.
 */
class SyncScreenLogicTest {

    private val loggedIn = SyncAuthState.LoggedIn("ivan@example.ru")
    private val planNewer = SyncPullPlanUi(
        remoteExportedAtLabel = "1 декабря 2026, 14:03",
        localLabel = "20 ноября 2026, 09:00",
        newerRemote = true,
    )
    private val planOlder = planNewer.copy(newerRemote = false)

    // ── syncVisibleSections (§5.3/§5.4/§5.5) ──

    @Test
    fun `not configured shows warn plate and disabled-entry login button`() {
        val s = syncVisibleSections(SyncAuthState.NotConfigured)
        assertTrue(SyncSection.WARN_NOT_CONFIGURED in s)
        assertTrue(SyncSection.LOGIN_BUTTON in s)
        assertFalse(SyncSection.PUSH_BUTTON in s)
        assertFalse(SyncSection.CANCEL_BUTTON in s)
    }

    @Test
    fun `not logged in shows token paste and login button`() {
        // Правка 19.12: вставка готового токена — главный путь, виден сразу.
        val s = syncVisibleSections(SyncAuthState.NotLoggedIn)
        assertEquals(listOf(SyncSection.TOKEN_PASTE, SyncSection.LOGIN_BUTTON), s)
    }

    @Test
    fun `waiting code shows plate manual code and cancel, hides push and pull`() {
        val s = syncVisibleSections(SyncAuthState.WaitingCode)
        assertEquals(
            listOf(
                SyncSection.WAITING_PLATE,
                SyncSection.MANUAL_CODE,
                SyncSection.CANCEL_BUTTON,
            ),
            s,
        )
    }

    @Test
    fun `logged in shows status push pull relogin logout`() {
        val s = syncVisibleSections(loggedIn)
        assertEquals(
            listOf(
                SyncSection.STATUS_LINE,
                SyncSection.PUSH_BUTTON,
                SyncSection.PULL_BUTTON,
                // Правка 19.12: поле токена остаётся — им меняют протухший токен.
                SyncSection.TOKEN_PASTE,
                SyncSection.RELOGIN_BUTTON,
                SyncSection.LOGOUT_BUTTON,
            ),
            s,
        )
    }

    @Test
    fun `logged in with pending relogin adds waiting plate manual code and cancel`() {
        val s = syncVisibleSections(loggedIn, reloginPending = true)
        assertEquals(
            listOf(
                SyncSection.STATUS_LINE,
                SyncSection.WAITING_PLATE,
                SyncSection.MANUAL_CODE,
                SyncSection.CANCEL_BUTTON,
                SyncSection.PUSH_BUTTON,
                SyncSection.PULL_BUTTON,
                SyncSection.TOKEN_PASTE,
                SyncSection.RELOGIN_BUTTON,
                SyncSection.LOGOUT_BUTTON,
            ),
            s,
        )
        // смена Диска не запирать нельзя: кнопка перевхода есть всегда в LoggedIn
        assertTrue(SyncSection.RELOGIN_BUTTON in syncVisibleSections(loggedIn))
    }

    @Test
    fun `pull dialog appears only when logged in with a plan`() {
        assertTrue(SyncSection.PULL_DIALOG in syncVisibleSections(loggedIn, planNewer))
        assertFalse(SyncSection.PULL_DIALOG in syncVisibleSections(loggedIn, null))
        // S-7: диалог pull не показывается ни в каком неавторизованном состоянии.
        assertFalse(
            SyncSection.PULL_DIALOG in
                syncVisibleSections(SyncAuthState.NotLoggedIn, planNewer),
        )
        assertFalse(
            SyncSection.PULL_DIALOG in
                syncVisibleSections(SyncAuthState.WaitingCode, planNewer),
        )
        assertFalse(
            SyncSection.PULL_DIALOG in
                syncVisibleSections(SyncAuthState.NotConfigured, planNewer),
        )
    }

    // ── syncStatusLines / syncStatusLabel (§5.3) ──

    @Test
    fun `logged in status line with date uses frozen russian prefix`() {
        assertEquals(
            listOf("Последняя синхронизация: 1 декабря 2026, 14:03"),
            syncStatusLines(loggedIn, "1 декабря 2026, 14:03"),
        )
    }

    @Test
    fun `null last sync renders never-synced line`() {
        assertEquals(listOf(SYNC_NEVER_SYNCED), syncStatusLines(loggedIn, null))
        assertEquals(SYNC_NEVER_SYNCED, syncStatusLabel("  "))
    }

    @Test
    fun `error line is appended after state line`() {
        val lines = syncStatusLines(loggedIn, null, "Яндекс Диск отвечает слишком часто — попробуйте позже")
        assertEquals(2, lines.size)
        assertEquals(SYNC_NEVER_SYNCED, lines[0])
        assertEquals("Яндекс Диск отвечает слишком часто — попробуйте позже", lines[1])
    }

    @Test
    fun `blank error line is ignored`() {
        assertEquals(listOf(SYNC_NEVER_SYNCED), syncStatusLines(loggedIn, null, "   "))
    }

    @Test
    fun `not logged in status contains frozen R10 encryption line verbatim`() {
        val lines = syncStatusLines(SyncAuthState.NotLoggedIn, null)
        assertEquals(1, lines.size)
        assertTrue(lines[0].contains("Данные хранятся на Яндекс Диске без дополнительного шифрования."))
    }

    @Test
    fun `not configured status is the client-id plate`() {
        // 18.12: плашка переведена на ввод ClientID в приложении (константа
        // обновлена сознательно) — тест держится за константу, не за литерал.
        assertEquals(
            listOf(SYNC_NOT_CONFIGURED_PLATE),
            syncStatusLines(SyncAuthState.NotConfigured, null),
        )
        assertTrue(SYNC_NOT_CONFIGURED_PLATE.contains("ClientID"))
    }

    // ── доступность кнопок ──

    @Test
    fun `login button disabled without configured client or while busy`() {
        assertFalse(syncLoginEnabled(SyncAuthState.NotConfigured, busy = false))
        assertFalse(syncLoginEnabled(SyncAuthState.NotLoggedIn, busy = true))
        assertTrue(syncLoginEnabled(SyncAuthState.NotLoggedIn, busy = false))
    }

    @Test
    fun `manual code enabled only with non-blank code and idle`() {
        assertFalse(syncManualCodeEnabled("", busy = false))
        assertFalse(syncManualCodeEnabled("  ", busy = false))
        assertFalse(syncManualCodeEnabled("code", busy = true))
        assertTrue(syncManualCodeEnabled("code", busy = false))
    }

    @Test
    fun `push button label switches to busy text`() {
        assertEquals("Синхронизация…", syncPushLabel(busy = true))
        assertEquals("Выгрузить на Диск", syncPushLabel(busy = false))
        assertFalse(syncActionsEnabled(busy = true))
        assertTrue(syncActionsEnabled(busy = false))
    }

    // ── диалог подтверждения pull (§5.5) ──

    @Test
    fun `pull dialog body names remote date and merge semantics`() {
        assertEquals(
            "Копия от 1 декабря 2026, 14:03. Данные будут слиты: последняя копия " +
                "побеждает, локальные записи не удаляются.",
            syncPullDialogBody(planNewer),
        )
    }

    @Test
    fun `pull dialog warn only when remote copy is older`() {
        assertNull(syncPullDialogWarn(planNewer))
        assertEquals(
            "Копия на Диске старше ваших последних выгрузок.",
            syncPullDialogWarn(planOlder),
        )
    }
}
