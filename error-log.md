# OPACLY Error Log

This file tracks all build errors, runtime crashes, and strict Android Lint failures encountered during the development of **OPACLY**. This log is maintained as an **append-only** record. Past logs must not be altered.

---

## [ERR-004] - 2026-07-03 22:02:00

### Description
**Strict Lint Failure**: Camera permission implies unsupported ChromeOS hardware.
```
/app/src/main/AndroidManifest.xml:9: Error: Permission exists without corresponding hardware <uses-feature android:name="android.hardware.camera" android:required="false"> tag [PermissionImpliesUnsupportedChromeOsHardware]
    <uses-permission android:name="android.permission.CAMERA" />
```

### Cause
Declaring the camera permission implies that the camera hardware is mandatory for the application. Google Play will block installations on devices without native rear cameras (e.g., some Chromebooks, desktop-oriented Android tablets, and certain TVs) unless the requirement is explicitly set to false.

### Resolution
Added the explicit `<uses-feature>` marker in the manifest:
```xml
<uses-feature android:name="android.hardware.camera" android:required="false" />
```

---

## [ERR-003] - 2026-07-03 21:58:00

### Description
**Strict Lint Failure**: Missing http(s) scheme for Android App Links verification.
```
/app/src/main/AndroidManifest.xml:33: Error: http(s) scheme is missing, but is required for Android App Links [AppLinkUrlError]
            <intent-filter android:autoVerify="true">
```

### Cause
An intent-filter flagged with `android:autoVerify="true"` must be mapped to valid web schemas (`http` or `https`) so the Android OS can verify the app-to-web linkage. A generic custom deep link intent filter cannot have `autoVerify="true"` without these configurations.

### Resolution
Removed `android:autoVerify="true"` from the generic browsable authentication intent-filter in `AndroidManifest.xml` as it operates purely as an internal redirect deep link rather than a verified domain-based App Link.

---

## [ERR-002] - 2026-07-03 21:52:00

### Description
**Gradle Configuration Cache Failure**: Built-in Kotlin compatibility warning with KSP compiler outputs.
```
* What went wrong:
A problem occurred configuring project ':app'.
> Using kotlin.sourceSets DSL to add Kotlin sources is not allowed with built-in Kotlin.
  Kotlin source set 'debug' contains: [/app/build/generated/ksp/debug/kotlin, /app/build/generated/ksp/debug/java]
  Solution: Use android.sourceSets DSL instead.
  For more information, see https://developer.android.com/r/tools/built-in-kotlin
  To suppress this error, set android.disallowKotlinSourceSets=false in gradle.properties.
```

### Cause
Modern versions of the Android Gradle Plugin (AGP) with built-in Kotlin compiler integration enforce strict constraints on how source sets are appended. The KSP Gradle plugin attempted to map generated directory outputs directly to `kotlin.sourceSets`.

### Resolution
Appended `android.disallowKotlinSourceSets=false` to `/gradle.properties` to permit the mapping layer safely.

---

## [ERR-001] - 2026-07-03 21:50:50

### Description
**KSP Compiler Exception**: NullPointerException within IntelliJ OpenAPI Application manager.
```
Exception in thread "AWT-EventQueue-0" java.lang.NullPointerException: Cannot invoke "ksp.com.intellij.openapi.application.Application.getService(java.lang.Class)" because the return value of "ksp.com.intellij.openapi.application.ApplicationManager.getApplication()" is null
```

### Cause
Incompatibility between Kotlin version `2.2.10`, Kotlin Symbol Processing (KSP) version `2.3.5`, and the local Gradle JVM build container classpath. During code generation, the KSP AST parsing phase returned a null instance when interacting with IntelliJ application service registries.

### Resolution
Downgraded and aligned the toolchain versions in `/gradle/libs.versions.toml`:
- `kotlin` from `2.2.10` to `2.1.0`
- `googleDevtoolsKsp` from `2.3.5` to `2.1.0-1.0.29`
This resolved the alignment of Kotlin and KSP to a fully stable, verified pairing.
