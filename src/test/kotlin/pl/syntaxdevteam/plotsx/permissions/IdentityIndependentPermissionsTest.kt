package pl.syntaxdevteam.plotsx.permissions

import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.bukkit.entity.Player
import java.lang.reflect.Proxy

class IdentityIndependentPermissionsTest {
    @Test
    fun `authorization relies on explicit permissions and never on player identity`() {
        val denied = player()
        val granted = player(setOf("plotsx.admin.bypass"))
        val operator = player(op = true)
        assertFalse(PermissionChecker.canBypassPlots(denied))
        assertTrue(PermissionChecker.canBypassPlots(granted))
        assertTrue(PermissionChecker.canBypassPlots(operator))
        assertFalse(PermissionChecker.has(denied, PermissionChecker.PermissionKey.ADMIN_BYPASS))
        assertTrue(PermissionChecker.has(granted, PermissionChecker.PermissionKey.ADMIN_BYPASS))
        assertTrue(PermissionChecker.has(operator, PermissionChecker.PermissionKey.ADMIN_BYPASS))
    }

    private fun player(permissions: Set<String> = emptySet(), op: Boolean = false): Player =
        Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, args ->
            when (method.name) {
                "isOp" -> op
                "hasPermission" -> args?.get(0) in permissions
                "getUniqueId", "getName" -> error("Authorization must not inspect player identity")
                else -> error("Unexpected authorization operation: ${method.name}")
            }
        } as Player
}
