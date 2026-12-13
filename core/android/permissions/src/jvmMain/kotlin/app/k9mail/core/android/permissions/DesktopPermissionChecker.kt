package app.k9mail.core.android.permissions

/**
 * Desktop has no runtime permissions, so every [Permission] is reported as [PermissionState.Granted].
 */
class DesktopPermissionChecker : PermissionChecker {
    override fun checkPermission(permission: Permission): PermissionState = PermissionState.Granted
}
