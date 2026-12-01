package pl.syntaxdevteam.plotsx.compatibility

import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryView
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType

// Paper 1.20.6 declares InventoryView as a class. Newer versions use an interface.
private val getTopInventory = MethodHandles.publicLookup().findVirtual(
    InventoryView::class.java,
    "getTopInventory",
    MethodType.methodType(Inventory::class.java),
)

internal fun Player.openTopInventory(): Inventory = getTopInventory.invokeExact(openInventory) as Inventory
