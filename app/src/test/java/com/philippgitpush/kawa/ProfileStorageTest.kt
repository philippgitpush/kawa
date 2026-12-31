package com.philippgitpush.kawa

import com.philippgitpush.kawa.data.Profile
import com.philippgitpush.kawa.data.ProfileStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileStorageTest {
    private val first = Profile(7L, "Sam", 1, "blue")
    private val second = Profile(42L, "Sam", 2, "green")

    @Test
    fun resolvesByIdEvenWhenNamesMatch() {
        val rows = listOf(first, second)
        assertEquals(second, ProfileStorage.resolve(rows, 42L))
        assertEquals(first, ProfileStorage.resolve(rows, null))
        assertEquals(first, ProfileStorage.resolve(rows.dropLast(1), 42L))
        assertNull(ProfileStorage.resolve(emptyList(), 42L))
    }

    @Test
    fun blankEditsKeepExistingFields() {
        assertEquals(second, ProfileStorage.edited(second, "  ", " ", null))
    }

    @Test
    fun editTrimsAndLimitsNameWithoutChangingOwnerOrOldSnapshot() {
        val edited = ProfileStorage.edited(second, "  " + "a".repeat(30), " red ", 0)
        assertEquals(Profile(42L, "a".repeat(24), 0, "red"), edited)
        assertEquals(Profile(42L, "Sam", 2, "green"), second)
    }
}
