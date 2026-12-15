package io.blacklight.music;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/**
 * Live client command /blacklightmusic for toggling, tuning, auditioning, opening the
 * visual control deck (/blacklightmusic ui), and inspecting Blacklight's dynamic soundtrack.
 */
@EventBusSubscriber(modid = BlacklightMusicAddonMod.MOD_ID, value = Dist.CLIENT)
public final class BlacklightMusicCommands {
    private static final String[] FORCE_OPTIONS = {
            "auto", "menu", "city", "red_zone", "stealth", "hive", "alert_chase", "horde_war", "boss"
    };

    private BlacklightMusicCommands() {}

    @SubscribeEvent
    public static void registerClientCommands(RegisterClientCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(Commands.literal("blacklightmusic")
                .executes(ctx -> sendStatus(ctx.getSource()))
                .then(Commands.literal("status").executes(ctx -> sendStatus(ctx.getSource())))
                .then(Commands.literal("ui").executes(ctx -> openUi()))
                .then(Commands.literal("gui").executes(ctx -> openUi()))
                .then(Commands.literal("on").executes(ctx -> {
                    if (MusicClientConfig.isLoaded()) {
                        MusicClientConfig.ENABLED.set(true);
                        MusicClientConfig.saveIfLoaded();
                    }
                    ctx.getSource().sendSuccess(() -> Component.translatable("music.blacklight.cmd.enabled"), false);
                    return 1;
                }))
                .then(Commands.literal("off").executes(ctx -> {
                    if (MusicClientConfig.isLoaded()) {
                        MusicClientConfig.ENABLED.set(false);
                        MusicClientConfig.saveIfLoaded();
                    }
                    BlacklightMusicDirector.stopAll();
                    ctx.getSource().sendSuccess(() -> Component.translatable("music.blacklight.cmd.disabled"), false);
                    return 1;
                }))
                .then(Commands.literal("volume")
                        .then(Commands.argument("percent", IntegerArgumentType.integer(0, 100))
                                .executes(ctx -> {
                                    int pct = IntegerArgumentType.getInteger(ctx, "percent");
                                    if (MusicClientConfig.isLoaded()) {
                                        MusicClientConfig.VOLUME.set(pct / 100.0D);
                                        MusicClientConfig.saveIfLoaded();
                                    }
                                    ctx.getSource().sendSuccess(
                                            () -> Component.translatable("music.blacklight.cmd.volume", pct), false);
                                    return 1;
                                })))
                .then(Commands.literal("gap")
                        .then(Commands.argument("seconds", IntegerArgumentType.integer(0, 30))
                                .executes(ctx -> {
                                    int secs = IntegerArgumentType.getInteger(ctx, "seconds");
                                    if (MusicClientConfig.isLoaded()) {
                                        MusicClientConfig.AMBIENT_TRACK_GAP_TICKS.set(secs * 20);
                                        MusicClientConfig.saveIfLoaded();
                                    }
                                    ctx.getSource().sendSuccess(
                                            () -> Component.translatable("music.blacklight.cmd.gap", secs), false);
                                    return 1;
                                })))
                .then(Commands.literal("menu")
                        .then(Commands.literal("on").executes(ctx -> setTitleMenu(ctx.getSource(), true)))
                        .then(Commands.literal("off").executes(ctx -> setTitleMenu(ctx.getSource(), false))))
                .then(Commands.literal("scope")
                        .then(Commands.literal("always").executes(ctx -> setScope(ctx.getSource(), MusicClientConfig.ScopeMode.ALWAYS)))
                        .then(Commands.literal("prototype").executes(ctx -> setScope(ctx.getSource(), MusicClientConfig.ScopeMode.PROTOTYPE_OR_CRISIS))))
                .then(Commands.literal("force")
                        .then(Commands.argument("cue", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(FORCE_OPTIONS, builder))
                                .executes(ctx -> handleForce(ctx.getSource(), StringArgumentType.getString(ctx, "cue")))))
                .then(Commands.literal("next").executes(ctx -> {
                    return switch (BlacklightMusicDirector.skipToNextTrack()) {
                        case SKIPPED -> {
                            ctx.getSource().sendSuccess(() -> Component.translatable("music.blacklight.cmd.next"), false);
                            yield 1;
                        }
                        case SINGLE_TRACK_ONLY -> {
                            ctx.getSource().sendFailure(Component.translatable("music.blacklight.cmd.next_single"));
                            yield 0;
                        }
                        case NO_ACTIVE_CUE -> {
                            ctx.getSource().sendFailure(Component.translatable("music.blacklight.cmd.next_none"));
                            yield 0;
                        }
                    };
                }))
                .then(Commands.literal("notify")
                        .then(Commands.literal("on").executes(ctx -> setNotify(ctx.getSource(), true)))
                        .then(Commands.literal("off").executes(ctx -> setNotify(ctx.getSource(), false))))
                .then(Commands.literal("reload").executes(ctx -> {
                    BlacklightMusicDirector.stopAll();
                    BlacklightMusicDirector.invalidateAvailabilityCache();
                    int loaded = BlacklightMusicDirector.availableCueCount();
                    ctx.getSource().sendSuccess(
                            () -> Component.translatable("music.blacklight.cmd.reloaded", loaded, MusicCue.values().length), false);
                    return 1;
                })));
    }

    private static int openUi() {
        Minecraft mc = Minecraft.getInstance();
        mc.tell(() -> mc.setScreen(new BlacklightMusicSettingsScreen(null)));
        return 1;
    }

    private static int setTitleMenu(CommandSourceStack source, boolean enabled) {
        if (MusicClientConfig.isLoaded()) {
            MusicClientConfig.PLAY_ON_TITLE_SCREEN.set(enabled);
            MusicClientConfig.saveIfLoaded();
        }
        source.sendSuccess(() -> Component.translatable(
                enabled ? "music.blacklight.cmd.menu_on" : "music.blacklight.cmd.menu_off"), false);
        return 1;
    }

    private static int setScope(CommandSourceStack source, MusicClientConfig.ScopeMode mode) {
        if (MusicClientConfig.isLoaded()) {
            MusicClientConfig.SCOPE.set(mode);
            MusicClientConfig.saveIfLoaded();
        }
        source.sendSuccess(() -> Component.translatable("music.blacklight.cmd.scope", mode.name()), false);
        return 1;
    }

    private static int setNotify(CommandSourceStack source, boolean enabled) {
        if (MusicClientConfig.isLoaded()) {
            MusicClientConfig.SHOW_NOW_PLAYING.set(enabled);
            MusicClientConfig.saveIfLoaded();
        }
        source.sendSuccess(() -> Component.translatable(
                enabled ? "music.blacklight.cmd.notify_on" : "music.blacklight.cmd.notify_off"), false);
        return 1;
    }

    private static int handleForce(CommandSourceStack source, String raw) {
        if ("auto".equalsIgnoreCase(raw) || "clear".equalsIgnoreCase(raw) || "none".equalsIgnoreCase(raw)) {
            BlacklightMusicDirector.setForcedCue(null);
            source.sendSuccess(() -> Component.translatable("music.blacklight.cmd.force_auto"), false);
            return 1;
        }
        MusicCue cue = MusicCue.fromCommandName(raw);
        if (cue == null) {
            source.sendFailure(Component.translatable("music.blacklight.cmd.unknown_cue", raw));
            return 0;
        }
        if (!BlacklightMusicDirector.isCueAvailable(cue)) {
            source.sendFailure(Component.translatable("music.blacklight.cmd.pack_missing_slot",
                    Component.translatable(cue.translationKey())));
            return 0;
        }
        BlacklightMusicDirector.setForcedCue(cue);
        source.sendSuccess(() -> Component.translatable("music.blacklight.cmd.force_set",
                Component.translatable(cue.translationKey())), false);
        return 1;
    }

    private static int sendStatus(CommandSourceStack source) {
        int loaded = BlacklightMusicDirector.availableCueCount();
        MusicCue active = BlacklightMusicDirector.activeCue();
        MusicCue forced = BlacklightMusicDirector.forcedCue();
        ResourceLocation track = BlacklightMusicDirector.activeTrackLocation();
        int volPct = Math.round(MusicClientConfig.volume() * 100.0F);
        Component activeLabel = active == null
                ? Component.translatable("music.blacklight.cmd.none")
                : Component.translatable(active.translationKey());
        String trackStr = track == null ? "-" : track.getPath();
        source.sendSuccess(() -> Component.translatable(
                "music.blacklight.cmd.status",
                MusicClientConfig.enabled() ? "ON" : "OFF",
                volPct,
                loaded,
                MusicCue.values().length,
                activeLabel,
                trackStr,
                forced == null ? "AUTO" : forced.commandName()), false);
        if (loaded == 0) {
            source.sendSuccess(() -> Component.translatable("music.blacklight.cmd.no_pack_hint"), false);
        } else {
            source.sendSuccess(() -> Component.translatable("music.blacklight.cmd.ui_hint"), false);
        }
        return 1;
    }
}
