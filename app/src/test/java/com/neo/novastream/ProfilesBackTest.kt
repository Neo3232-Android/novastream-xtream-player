package com.neo.novastream

import com.neo.novastream.ui.profilesBackEnabled
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfilesBackTest {

    @Test
    fun backReturnsWhenProfilesExistAndNoDialog() {
        assertTrue(profilesBackEnabled(canGoBack = true, showEditor = false, confirmDelete = false))
    }

    @Test
    fun backDisabledOnFirstRun() {
        assertFalse(profilesBackEnabled(canGoBack = false, showEditor = false, confirmDelete = false))
    }

    @Test
    fun dialogsHandleTheirOwnBack() {
        assertFalse(profilesBackEnabled(canGoBack = true, showEditor = true, confirmDelete = false))
        assertFalse(profilesBackEnabled(canGoBack = true, showEditor = false, confirmDelete = true))
    }
}
