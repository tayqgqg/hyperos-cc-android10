# fwrefs: 24 kelas framework MIUI yang dirujuk plugin tapi tidak didefinisikannya

`com.miui.misight.{MiEvent,MiSight}`, `com.xiaomi.mimotion.MimotionUtils`, `miui.app.{IFreeformCallback$Stub, MiuiFreeFormManager, MiuiFreeFormManager$MiuiFreeFormStackInfo}`,
`miui.content.pm.{IPreloadedAppManager, IPreloadedAppManager$Stub}`, `miui.content.res.{IconCustomizer, ThemeNativeUtils, ThemeResources, ThemeResourcesSystem}`,
`miui.io.IoUtils`, `miui.os.Build`, `miui.security.SecurityManager`, `miui.securityspace.CrossUserUtils`, `miui.telephony.{TelephonyManager, TelephonyManagerEx}`,
`miui.util.{DeviceLevel, HapticFeedbackUtil, HashUtils, NotificationFilterHelper, ReflectionUtils, TypefaceUtils}`.

Banyak di antaranya kemungkinan sudah ada di MIUI 12.0.3 (`miui.os.Build`, `HapticFeedbackUtil`, `ReflectionUtils`, `ThemeResources`, ...).
Kelas yang benar-benar hilang tidak bisa ditebak dari sini: probe v0.6 mencetak `FW present/MISSING <kelas>` untuk untuk ke-24 kelas itu di perangkat.

`DeviceLevel` (2 field boolean + `getMiuiLiteVersion()I`) sudah di-shim di `host-shims/` dengan nilai konservatif (bukan perangkat lite/middle).
Method ref tidak membawa status static/instance; `DeviceLevel` diasumsikan static (kelas utilitas).
