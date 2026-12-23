package io.opacly.app.ui.auth

// Debug shortcuts fill only an email. Every account still requires server authentication.
internal val signInPresets = listOf(
    Triple("opacly.main.1@gmail.com", "Primary Admin", "ADMIN"),
    Triple("demo.admin@demo.io", "Demo Admin", "ADMIN"),
    Triple("customer@demo.io", "Demo Driver", "DRIVER"),
    Triple("vendor@demo.io", "Demo Operator", "OWNER")
)
