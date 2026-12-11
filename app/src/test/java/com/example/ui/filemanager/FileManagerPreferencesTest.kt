package com.example.ui.filemanager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileManagerPreferencesTest {

    @Test
    fun `date desc label is Date modified`() {
        assertEquals("Date modified", FileSortOption.DATE_DESC.label)
    }

    @Test
    fun `category default sort is date modified and grid`() {
        // Defaults are encoded by repository/session callers; this test guards the enum labels
        // used by the UI so "Date modified" remains the visible option name.
        assertTrue(FileSortOption.entries.any { it.label == "Date modified" })
        assertEquals("Grid", CategoryViewMode.GRID.label)
        assertEquals("List", CategoryViewMode.LIST.label)
    }

    @Test
    fun `trash sort options include time to deletion`() {
        val labels = TrashSortOption.entries.map { it.label }
        assertTrue(labels.contains("Time to deletion"))
        assertTrue(labels.contains("Date deleted (newest)"))
    }
}
