package lw;

import java.util.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;

public class LivesMod implements ModInitializer {
    private final Core core = new Core(FabricLoader.getInstance().getConfigDir().resolve("livesweapons.properties"));
    private final List<String> bans = new ArrayList<>();
    private int ticks;

    private static void run(MinecraftServer server, String command) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
    }

    private static Core.Weapon held(ServerPlayer p) {
        var data = p.getMainHandItem().get(DataComponents.CUSTOM_MODEL_DATA);
        return data == null || data.getString(0) == null ? null : Core.Weapon.byId(data.getString(0));
    }

    @Override public void onInitialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> core.join(handler.player.getUUID()));

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (String name : bans) run(server, "ban " + name + " " + Core.BAN_REASON);
            bans.clear();
            if (ticks++ % 20 == 0)
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    p.displayClientMessage(Component.literal(core.hearts(p.getUUID())), true);
                    for (String command : core.tagCommands(p.getUUID(), p.getScoreboardName()))
                        run(server, command);
                }
        });

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayer p && core.die(p.getUUID())) bans.add(p.getScoreboardName());
        });

        ServerLivingEntityEvents.AFTER_DAMAGE.register((victim, source, base, taken, blocked) -> {
            if (blocked || taken <= 0 || source.getDirectEntity() != source.getEntity()) return;
            if (!(source.getEntity() instanceof ServerPlayer p)) return;
            Core.Weapon w = held(p);
            if (w == Core.Weapon.RIFT) {
                core.marks.put(p.getUUID(), victim.getUUID());
            } else if (w == Core.Weapon.CLEAVE) {
                if (core.ready(p.getUUID(), w)) {
                    var level = p.level();
                    for (LivingEntity near : level.getEntitiesOfClass(LivingEntity.class, victim.getBoundingBox().inflate(3)))
                        if (near != p && near != victim) near.hurtServer(level, level.damageSources().magic(), 6);
                }
            } else if (w != null && w.hitCommand(p.getUUID(), victim.getUUID()) != null && core.ready(p.getUUID(), w)) {
                run(p.level().getServer(), w.hitCommand(p.getUUID(), victim.getUUID()));
            }
        });

        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (!(player instanceof ServerPlayer p) || hand != InteractionHand.MAIN_HAND
                    || held(p) == null) return InteractionResult.PASS;
            if (held(p) == Core.Weapon.KATANA) {
                if (core.ready(p.getUUID(), Core.Weapon.KATANA)) {
                    p.setDeltaMovement(p.getLookAngle().scale(1.8));
                    p.connection.send(new ClientboundSetEntityMotionPacket(p));
                }
            } else if (held(p) == Core.Weapon.RIFT) swap(p);
            else return InteractionResult.PASS;
            return InteractionResult.SUCCESS;
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> {
            var root = Commands.literal("lw").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS));
            for (Core.Weapon w : Core.Weapon.values())
                root.then(Commands.literal(w.id()).executes(ctx -> {
                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                    if (w == Core.Weapon.CODEX) core.savePlace(p.getUUID(), "origin", place(p));
                    run(ctx.getSource().getServer(), w.giveCommand(p.getScoreboardName()));
                    return 1;
                }));
            dispatcher.register(root);

            var lives = Commands.literal("lives").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS));
            lives.then(Commands.literal("set").then(Commands.argument("player", EntityArgument.player())
                .then(Commands.argument("number", IntegerArgumentType.integer(0, Core.MAX_LIVES)).executes(ctx -> {
                    ServerPlayer p = EntityArgument.getPlayer(ctx, "player");
                    int n = IntegerArgumentType.getInteger(ctx, "number");
                    core.set(p.getUUID(), n);
                    if (n == 0) bans.add(p.getScoreboardName());
                    return 1;
                }))));
            dispatcher.register(lives);

            var book = Commands.literal("lwbook");
            for (Core.Page page : Core.Page.values())
                book.then(Commands.literal(page.id()).executes(ctx -> {
                    use(ctx.getSource().getPlayerOrException(), page);
                    return 1;
                }));
            book.then(Commands.literal("setgateway").executes(ctx -> {
                ServerPlayer p = ctx.getSource().getPlayerOrException();
                if (held(p) == Core.Weapon.CODEX) core.savePlace(p.getUUID(), "gateway", place(p));
                return 1;
            }));
            dispatcher.register(book);
        });
    }

    private static String place(ServerPlayer p) {
        return p.level().dimension().identifier() + " " + p.getX() + " " + p.getY() + " " + p.getZ();
    }

    private void use(ServerPlayer p, Core.Page page) {
        if (held(p) != Core.Weapon.CODEX) return;
        if (p.experienceLevel < page.cost) {
            p.sendSystemMessage(Component.literal("You need " + page.cost + " levels"));
            return;
        }
        var commands = core.pageCommands(page, p.getUUID(), p.getScoreboardName());
        if (commands.isEmpty()) {
            p.sendSystemMessage(Component.literal("No spot saved yet"));
            return;
        }
        p.giveExperienceLevels(-page.cost);
        for (String command : commands) run(p.level().getServer(), command);
    }

    private Entity lookedAt(ServerPlayer p) {
        var eye = p.getEyePosition();
        var look = p.getLookAngle();
        Entity best = null;
        double range = 16.0 * Math.min(p.requestedViewDistance(),
                p.level().getServer().getPlayerList().getViewDistance());
        double bestDot = 0.98;
        for (Entity o : p.level().getEntities(p, p.getBoundingBox().inflate(range))) {
            var to = o.getBoundingBox().getCenter().subtract(eye);
            double dot = to.normalize().dot(look);
            if (to.length() <= range && dot > bestDot && p.level().clip(new ClipContext(eye, eye.add(to),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.MISS) {
                best = o;
                bestDot = dot;
            }
        }
        return best;
    }

    private void swap(ServerPlayer p) {
        UUID mark = core.marks.get(p.getUUID());
        Entity o = mark != null ? p.level().getEntity(mark) : lookedAt(p);
        if (o == null || !o.isAlive() || o.level() != p.level()) {
            core.marks.remove(p.getUUID());
            return;
        }
        if (!core.ready(p.getUUID(), Core.Weapon.RIFT)) return;
        p.stopRiding();
        o.stopRiding();
        o.ejectPassengers();
        double x = p.getX(), y = p.getY(), z = p.getZ();
        float yaw = p.getYRot(), pitch = p.getXRot();
        p.teleportTo(p.level(), o.getX(), o.getY(), o.getZ(), Set.of(), o.getYRot(), o.getXRot(), false);
        o.teleportTo(p.level(), x, y, z, Set.of(), yaw, pitch, false);
        core.marks.remove(p.getUUID());
    }
}
