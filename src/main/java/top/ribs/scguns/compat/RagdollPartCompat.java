package top.ribs.scguns.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Optional compatibility with sable_player_ragdoll.
 * <p>
 * Ragdoll bodies are made of Sable sublevel blocks, so a gun projectile that hits a ragdoll
 * part block never collides with the hidden source player entity. Vanilla projectiles are
 * forwarded to the player by sable_player_ragdoll's ProjectileImpactEvent listener, but
 * Scorched Guns projectiles extend Entity directly and never fire that event.
 * <p>
 * Reflection is used so the mod still loads without sable_player_ragdoll installed.
 */
public final class RagdollPartCompat {
    private static boolean unavailable;

    @Nullable
    private static Class<?> ragdollPartBlockClass;
    @Nullable
    private static Class<?> ragdollPartBlockEntityClass;
    @Nullable
    private static Method ragdollIdentityMethod;
    @Nullable
    private static Method sourceMethod;
    @Nullable
    private static Method severedMethod;
    @Nullable
    private static Field pipeActiveField;

    private RagdollPartCompat() {
    }

    @Nullable
    public static ServerPlayer findRagdollPlayer(ServerLevel level, BlockPos pos, Block block, @Nullable LivingEntity shooter) {
        if (!ensureReflection() || !ragdollPartBlockClass.isInstance(block)) {
            return null;
        }

        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (!ragdollPartBlockEntityClass.isInstance(blockEntity)) {
            return null;
        }

        try {
            Object identity = ragdollIdentityMethod.invoke(blockEntity);
            if (identity == null || Boolean.TRUE.equals(severedMethod.invoke(identity))) {
                return null;
            }

            Object sourceId = sourceMethod.invoke(identity);
            if (!(sourceId instanceof UUID uuid)) {
                return null;
            }

            Entity target = level.getEntity(uuid);
            if (!(target instanceof ServerPlayer ragdolled) || !ragdolled.isAlive()) {
                return null;
            }

            if (shooter != null) {
                if (shooter.getUUID().equals(ragdolled.getUUID())) {
                    return null;
                }
                if (shooter instanceof Player player && !player.canHarmPlayer(ragdolled)) {
                    return null;
                }
            }

            return ragdolled;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    public static void runWithPipeActive(Runnable action) {
        ThreadLocal<Boolean> pipeActive = pipeActiveFlag();
        if (pipeActive == null) {
            action.run();
            return;
        }

        boolean previous = Boolean.TRUE.equals(pipeActive.get());
        pipeActive.set(true);
        try {
            action.run();
        } finally {
            pipeActive.set(previous);
        }
    }

    @Nullable
    private static ThreadLocal<Boolean> pipeActiveFlag() {
        if (!ensureReflection()) {
            return null;
        }

        try {
            @SuppressWarnings("unchecked")
            ThreadLocal<Boolean> flag = (ThreadLocal<Boolean>) pipeActiveField.get(null);
            return flag;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private static boolean ensureReflection() {
        if (unavailable) {
            return false;
        }
        if (ragdollPartBlockClass != null) {
            return true;
        }

        try {
            Class<?> partBlock = Class.forName("dev.leo.sableplayerragdoll.block.RagdollPartBlock");
            Class<?> partBlockEntity = Class.forName("dev.leo.sableplayerragdoll.block.entity.RagdollPartBlockEntity");
            Class<?> blockIdentity = Class.forName("dev.leo.sableplayerragdoll.physics.RagdollBlockIdentity");
            Class<?> sessionManager = Class.forName("dev.leo.sableplayerragdoll.physics.RagdollSessionManager");

            ragdollPartBlockEntityClass = partBlockEntity;
            ragdollIdentityMethod = partBlockEntity.getMethod("ragdollIdentity");
            sourceMethod = blockIdentity.getMethod("source");
            severedMethod = blockIdentity.getMethod("severed");
            pipeActiveField = sessionManager.getField("RAGDOLL_PIPE_ACTIVE");
            ragdollPartBlockClass = partBlock;
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            unavailable = true;
            return false;
        }
    }
}
