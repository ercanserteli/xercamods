package xerca.xercapaint.tests;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

/**
 * The game test world is kept between runs and its saved entities load after a test's structure clears its area, so a
 * test that counts canvases or drops first removes what earlier runs left there
 */
final class TestAreas {
    private TestAreas() {
    }

    static void clearEntities(GameTestHelper helper, int size) {
        AABB area = new AABB(helper.absolutePos(BlockPos.ZERO)).expandTowards(size, size, size);
        helper.getLevel().getEntitiesOfClass(Entity.class, area, entity -> !(entity instanceof Player)).forEach(Entity::discard);
    }
}
