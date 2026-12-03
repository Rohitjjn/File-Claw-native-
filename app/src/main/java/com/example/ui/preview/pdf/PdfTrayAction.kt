package com.example.ui.preview.pdf

/** Stable PDF reading tray order preserving all existing PDF actions. */
enum class PdfTrayAction(val label: String) {
    PAGE("Page"),
    ROTATE("Rotate"),
    SEARCH("Search"),
    PRINT("Print"),
    SHARE("Share")
}
