# Overlay maintenance notes

The result overlay is inflated by `FuelCalculatorAccessibilityService`, which is not an
Activity and does not inherit the app's Activity theme. Inflate Material widgets with an
explicit `ContextThemeWrapper` using `R.style.Theme_TanqueCerto`; otherwise Material theme
enforcement can throw while the result layout is inflated.

The result overlay is defined in `app/src/main/res/layout/layout_fuel_result.xml` and wired
in `FuelCalculatorAccessibilityService.showResultCard()`. Keep these in sync when changing
the overlay:

- Match each `findViewById<T>()` type to the actual XML widget. For example, a `<TextView>`
  must not be retrieved as `Button`, and an `<ImageButton>` must be retrieved as
  `ImageButton` (or a compatible superclass).
- Only look up IDs that exist in the current layout. Removed or renamed controls must have
  their Kotlin listeners and lookups updated in the same change.
- Recheck the complete overlay setup path after layout changes, including manual price
  editing and close behavior. A cast or missing-view failure during `showResultCard()` can
  escape the read-error handler and crash the accessibility service process.
- Build with `.\gradlew.bat assembleDebug`. For overlay changes, install the APK and verify
  the card on a device with overlay and accessibility permissions enabled; an install may
  require re-enabling the accessibility service before the widget appears.
