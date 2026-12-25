package red.jackf.chesttracker.impl.memory;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import red.jackf.chesttracker.api.memory.Memory;
import red.jackf.chesttracker.api.providers.MemoryBuilder;

import java.util.HashMap;
import java.util.Map;

/** Live player inventory, independent of which container menu is currently open. */
final class InventoryShulkers {
    private ItemStack[] slots = new ItemStack[0];

    boolean update(Inventory inventory) {
        boolean changed = slots.length != inventory.getContainerSize();
        if (changed) slots = new ItemStack[inventory.getContainerSize()];
        for (int slot = 0; slot < slots.length; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!(stack.getItem() instanceof BlockItem item && item.getBlock() instanceof ShulkerBoxBlock))
                stack = ItemStack.EMPTY;
            // Copies also catch in-place changes to the box's container component.
            if (slots[slot] == null || !ItemStack.matches(slots[slot], stack)) {
                slots[slot] = stack.copy();
                changed = true;
            }
        }
        return changed;
    }

    MemoryKeyImpl snapshot() {
        Map<BlockPos, Memory> boxes = new HashMap<>();
        for (int slot = 0; slot < slots.length; slot++) {
            ItemStack stack = slots[slot];
            if (stack.isEmpty()) continue;
            var contents = stack.get(DataComponents.CONTAINER);
            if (contents == null) continue;
            var items = contents.nonEmptyItemCopyStream().toList();
            if (items.isEmpty()) continue;
            // Preserve separate containers even for identical boxes or modded stacks.
            for (int index = 0; index < stack.getCount(); index++) {
                boxes.put(new BlockPos(slot, index, 0), MemoryBuilder.create(items)
                        .inContainer(((BlockItem) stack.getItem()).getBlock())
                        .withCustomName(stack.get(DataComponents.CUSTOM_NAME))
                        .build());
            }
        }
        return new MemoryKeyImpl(boxes, Map.of());
    }
}
