package com.github.xandergos.terraindiffusionmc.world;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.Predicate;

/**
 * Who may use Orogeny's teleport and debug commands (/orogeny-find, /orogeny-column): operators (permission level 2,
 * like /tp), the server console, and in singleplayer the world's owner even with cheats off (Calvin, Nov 2: on a
 * public server anyone could teleport anywhere with /orogeny-find).
 */
public final class CommandAccess {
    private static final Predicate<CommandSourceStack> OPERATORS = Commands.hasPermission(
            new net.minecraft.server.permissions.PermissionCheck.Require(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER));

    private CommandAccess() {
    }

    /**
     * The commands' {@code requires} check. Fabric API for 26.4 only accepts vanilla's permission checks or its own
     * permission predicates there (a plain lambda stops the command tree from loading), so the check is wrapped in a
     * Fabric custom predicate over the command source.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static final Predicate<CommandSourceStack> REQUIREMENT = (Predicate) net.fabricmc.fabric.api.permission.v1.PermissionPredicates.custom(
            ctx -> {
                CommandSourceStack source = ctx.get(net.fabricmc.fabric.api.permission.v1.PermissionContext.COMMAND_SOURCE_STACK);
                return source != null && operatorOrOwner(source);
            }, false);

    public static boolean operatorOrOwner(CommandSourceStack source) {
        if (OPERATORS.test(source)) return true;
        ServerPlayer player = source.getPlayer();
        return player != null && source.getServer().isSingleplayer()
                && source.getServer().isSingleplayerOwner(player.nameAndId());
    }
}
