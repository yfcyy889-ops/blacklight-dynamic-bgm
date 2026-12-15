package io.blacklight.music;

import com.codex.blacklight.client.BlacklightUi;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.DoubleConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * In-game visual control deck for Blacklight's dynamic soundtrack director.
 * - Never pauses singleplayer (isPauseScreen() == false) so auditioning and volume changes apply live.
 * - Suppresses MC 1.21.1 vanilla blur renderBackground() so custom panel and text never get painted over.
 * - Responsive compact layout fits cleanly down to 426x240 (854x480 @ GUI 2 / 1280x720 @ GUI 3 / 1080p @ GUI 4).
 * - Refreshes audition & Next Track button active/selection states in tick() without rebuilding widgets mid-drag.
 */
public final class BlacklightMusicSettingsScreen extends Screen {
    private final Screen parent;
    private Layout layout;
    private boolean dirtySlider;
    private Button autoBtn;
    private final Map<MusicCue, Button> cueButtons = new EnumMap<>(MusicCue.class);
    private Button nextBtn;

    public record Layout(
            boolean compact,
            int panelLeft,
            int panelTop,
            int panelRight,
            int panelBottom,
            int innerLeft,
            int innerWidth,
            int colWidth,
            int btnHeight,
            int rowStep,
            int titleY,
            int statusY,
            int rowsTopY,
            int auditionHeaderY,
            int auditionTopY,
            int auditionStep,
            int bottomBarY) {

        /** Pure deterministic layout calculation verified by offline unit tests across all standard MC viewports. */
        public static Layout compute(int screenW, int screenH) {
            boolean compact = screenH < 285;
            int panelW = Math.min(452, Math.max(240, screenW - 16));
            int panelLeft = Math.max(4, (screenW - panelW) / 2);
            int panelRight = Math.min(screenW - 4, panelLeft + panelW);
            int actualPanelW = panelRight - panelLeft;
            int padX = 10;
            int innerLeft = panelLeft + padX;
            int innerWidth = Math.max(200, actualPanelW - padX * 2);
            int colWidth = (innerWidth - 6) / 2;

            int btnH = compact ? 16 : 18;
            int rowStep = compact ? 18 : 22;
            int audStep = compact ? 18 : 21;
            int headerGap = compact ? 3 : 7;
            int botGap = compact ? 5 : 8;
            int bottomPad = compact ? 6 : 8;

            int totalH = 31 + 5 * rowStep + headerGap + 11 + 2 * audStep + btnH + botGap + btnH + bottomPad;
            int panelTop = compact ? Math.max(2, (screenH - totalH) / 2) : Math.max(8, (screenH - totalH) / 2);
            int titleY = panelTop + 6;
            int statusY = panelTop + 18;
            int rowsTopY = panelTop + 31;
            int row5Bottom = rowsTopY + 4 * rowStep + btnH;
            int auditionHeaderY = row5Bottom + headerGap;
            int auditionTopY = auditionHeaderY + 11;
            int audBottom = auditionTopY + 2 * audStep + btnH;
            int bottomBarY = audBottom + botGap;
            int panelBottom = bottomBarY + btnH + bottomPad;

            return new Layout(
                    compact, panelLeft, panelTop, panelRight, panelBottom,
                    innerLeft, innerWidth, colWidth, btnH, rowStep,
                    titleY, statusY, rowsTopY, auditionHeaderY, auditionTopY, audStep, bottomBarY);
        }
    }

    public BlacklightMusicSettingsScreen(Screen parent) {
        super(Component.translatable("screen.blacklight.music.title"));
        this.parent = parent;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Drawn manually in render() before super.render() so vanilla blur never covers custom UI chrome.
    }

    @Override
    protected void init() {
        cueButtons.clear();
        autoBtn = null;
        nextBtn = null;
        layout = Layout.compute(width, height);
        int left = layout.innerLeft();
        int colW = layout.colWidth();
        int rightColX = left + colW + 6;
        int btnH = layout.btnHeight();
        int y = layout.rowsTopY();
        int step = layout.rowStep();

        // Row 1: Master Enabled + Title Menu Music
        addRenderableWidget(Button.builder(toggleLabel("screen.blacklight.music.enabled", MusicClientConfig.enabled()), b -> {
            if (MusicClientConfig.isLoaded()) {
                boolean next = !MusicClientConfig.enabled();
                MusicClientConfig.ENABLED.set(next);
                MusicClientConfig.saveIfLoaded();
                if (!next) BlacklightMusicDirector.stopAll();
                b.setMessage(toggleLabel("screen.blacklight.music.enabled", next));
                refreshDynamicButtons();
            }
        }).bounds(left, y, colW, btnH).build());

        addRenderableWidget(Button.builder(toggleLabel("screen.blacklight.music.title_menu", MusicClientConfig.playOnTitleScreen()), b -> {
            if (MusicClientConfig.isLoaded()) {
                boolean next = !MusicClientConfig.playOnTitleScreen();
                MusicClientConfig.PLAY_ON_TITLE_SCREEN.set(next);
                MusicClientConfig.saveIfLoaded();
                b.setMessage(toggleLabel("screen.blacklight.music.title_menu", next));
            }
        }).bounds(rightColX, y, colW, btnH).build());
        y += step;

        // Row 2: Scope + Suppress Vanilla
        addRenderableWidget(Button.builder(scopeLabel(), b -> {
            if (MusicClientConfig.isLoaded()) {
                var next = MusicClientConfig.scope() == MusicClientConfig.ScopeMode.ALWAYS
                        ? MusicClientConfig.ScopeMode.PROTOTYPE_OR_CRISIS
                        : MusicClientConfig.ScopeMode.ALWAYS;
                MusicClientConfig.SCOPE.set(next);
                MusicClientConfig.saveIfLoaded();
                b.setMessage(scopeLabel());
            }
        }).bounds(left, y, colW, btnH).build());

        addRenderableWidget(Button.builder(toggleLabel("screen.blacklight.music.suppress_vanilla", MusicClientConfig.suppressVanillaMusic()), b -> {
            if (MusicClientConfig.isLoaded()) {
                boolean next = !MusicClientConfig.suppressVanillaMusic();
                MusicClientConfig.SUPPRESS_VANILLA_MUSIC.set(next);
                MusicClientConfig.saveIfLoaded();
                b.setMessage(toggleLabel("screen.blacklight.music.suppress_vanilla", next));
            }
        }).bounds(rightColX, y, colW, btnH).build());
        y += step;

        // Row 3: Yield to Jukebox + Mood Toast Notice
        addRenderableWidget(Button.builder(toggleLabel("screen.blacklight.music.jukebox_yield", MusicClientConfig.yieldToJukebox()), b -> {
            if (MusicClientConfig.isLoaded()) {
                boolean next = !MusicClientConfig.yieldToJukebox();
                MusicClientConfig.YIELD_TO_JUKEBOX.set(next);
                MusicClientConfig.saveIfLoaded();
                b.setMessage(toggleLabel("screen.blacklight.music.jukebox_yield", next));
            }
        }).bounds(left, y, colW, btnH).build());

        addRenderableWidget(Button.builder(toggleLabel("screen.blacklight.music.now_playing", MusicClientConfig.showNowPlaying()), b -> {
            if (MusicClientConfig.isLoaded()) {
                boolean next = !MusicClientConfig.showNowPlaying();
                MusicClientConfig.SHOW_NOW_PLAYING.set(next);
                MusicClientConfig.saveIfLoaded();
                b.setMessage(toggleLabel("screen.blacklight.music.now_playing", next));
            }
        }).bounds(rightColX, y, colW, btnH).build());
        y += step;

        // Row 4: Volume slider (full width) — updates button states in place without ever breaking drag capture.
        addRenderableWidget(new MusicSlider(left, y, layout.innerWidth(), btnH,
                MusicClientConfig.volume(),
                v -> Component.translatable("screen.blacklight.music.volume", Math.round(v * 100.0D)),
                v -> {
                    if (MusicClientConfig.isLoaded()) {
                        MusicClientConfig.VOLUME.set(Math.clamp(v, 0.0D, 1.0D));
                        dirtySlider = true;
                        refreshDynamicButtons();
                    }
                },
                this::flushSliderSave));
        y += step;

        // Row 5: Crossfade duration + Calm track breather gap
        double cfNorm = (MusicClientConfig.crossfadeTicks() - 10.0D) / 190.0D;
        addRenderableWidget(new MusicSlider(left, y, colW, btnH,
                Math.clamp(cfNorm, 0.0D, 1.0D),
                v -> {
                    int ticks = 10 + (int) Math.round(v * 190.0D);
                    return Component.translatable("screen.blacklight.music.crossfade", String.format(Locale.ROOT, "%.1fs", ticks / 20.0D));
                },
                v -> {
                    if (MusicClientConfig.isLoaded()) {
                        MusicClientConfig.CROSSFADE_TICKS.set(Math.clamp(10 + (int) Math.round(v * 190.0D), 10, 200));
                        dirtySlider = true;
                    }
                },
                this::flushSliderSave));

        double gapNorm = MusicClientConfig.ambientTrackGapTicks() / 600.0D;
        addRenderableWidget(new MusicSlider(rightColX, y, colW, btnH,
                Math.clamp(gapNorm, 0.0D, 1.0D),
                v -> {
                    int secs = (int) Math.round(v * 30.0D);
                    return Component.translatable("screen.blacklight.music.track_gap", secs);
                },
                v -> {
                    if (MusicClientConfig.isLoaded()) {
                        MusicClientConfig.AMBIENT_TRACK_GAP_TICKS.set(Math.clamp((int) Math.round(v * 30.0D) * 20, 0, 600));
                        dirtySlider = true;
                    }
                },
                this::flushSliderSave));

        // Audition strip: Auto + 8 cues across 3 tidy rows of 3 buttons
        int cols = 3;
        int btnW = (layout.innerWidth() - (cols - 1) * 4) / cols;
        MusicCue[] allCues = MusicCue.values();
        int totalBtns = 1 + allCues.length;
        for (int i = 0; i < totalBtns; i++) {
            int row = i / cols;
            int col = i % cols;
            int bx = left + col * (btnW + 4);
            int by = layout.auditionTopY() + row * layout.auditionStep();
            if (i == 0) {
                autoBtn = Button.builder(Component.translatable("screen.blacklight.music.audition_auto"), b -> {
                    BlacklightMusicDirector.setForcedCue(null);
                    refreshDynamicButtons();
                }).bounds(bx, by, btnW, btnH).build();
                addRenderableWidget(autoBtn);
            } else {
                MusicCue cue = allCues[i - 1];
                Button btn = Button.builder(Component.translatable(cue.translationKey()), b -> {
                    BlacklightMusicDirector.setForcedCue(cue);
                    refreshDynamicButtons();
                }).bounds(bx, by, btnW, btnH).build();
                cueButtons.put(cue, btn);
                addRenderableWidget(btn);
            }
        }

        // Bottom control bar: Next Track | Reload Pack | Done
        int botY = layout.bottomBarY();
        int botW = (layout.innerWidth() - 8) / 3;
        nextBtn = Button.builder(Component.translatable("screen.blacklight.music.next_track"), b ->
                BlacklightMusicDirector.skipToNextTrack()).bounds(left, botY, botW, btnH).build();
        addRenderableWidget(nextBtn);

        addRenderableWidget(Button.builder(Component.translatable("screen.blacklight.music.reload_pack"), b -> {
            BlacklightMusicDirector.stopAll();
            BlacklightMusicDirector.invalidateAvailabilityCache();
            refreshDynamicButtons();
        }).bounds(left + botW + 4, botY, botW, btnH).build());

        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(left + 2 * (botW + 4), botY, layout.innerWidth() - 2 * (botW + 4), btnH).build());

        refreshDynamicButtons();
    }

    @Override
    public void tick() {
        super.tick();
        refreshDynamicButtons();
    }

    private void refreshDynamicButtons() {
        boolean canAudition = MusicClientConfig.enabled()
                && MusicClientConfig.volume() > 0.001F
                && BlacklightMusicDirector.isAudioAudible(Minecraft.getInstance());
        MusicCue forced = BlacklightMusicDirector.forcedCue();

        if (autoBtn != null) {
            autoBtn.active = canAudition;
            autoBtn.setMessage(Component.literal(forced == null ? "▶ " : "")
                    .append(Component.translatable("screen.blacklight.music.audition_auto")));
        }
        for (var entry : cueButtons.entrySet()) {
            MusicCue cue = entry.getKey();
            Button btn = entry.getValue();
            btn.active = canAudition && BlacklightMusicDirector.isCueAvailable(cue);
            btn.setMessage(Component.literal(forced == cue ? "▶ " : "")
                    .append(Component.translatable(cue.translationKey())));
        }
        if (nextBtn != null) {
            MusicCue curCue = BlacklightMusicDirector.activeCue();
            nextBtn.active = canAudition && curCue != null && BlacklightMusicDirector.hasMultipleTracks(curCue);
        }
    }

    private void flushSliderSave() {
        if (dirtySlider) {
            MusicClientConfig.saveIfLoaded();
            dirtySlider = false;
        }
    }

    private Component toggleLabel(String key, boolean on) {
        return Component.translatable(key)
                .append(": ")
                .append(Component.translatable(on ? "options.on" : "options.off"));
    }

    private Component scopeLabel() {
        String key = MusicClientConfig.scope() == MusicClientConfig.ScopeMode.ALWAYS
                ? "screen.blacklight.music.scope_always"
                : "screen.blacklight.music.scope_prototype";
        return Component.translatable("screen.blacklight.music.scope").append(": ").append(Component.translatable(key));
    }

    @Override
    public void removed() {
        flushSliderSave();
        super.removed();
    }

    @Override
    public void onClose() {
        flushSliderSave();
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (layout == null) {
            layout = Layout.compute(width, height);
        }
        BlacklightUi.backdrop(g, width, height);
        BlacklightUi.panel(g, layout.panelLeft(), layout.panelTop(), layout.panelRight(), layout.panelBottom());

        BlacklightUi.title(g, font, title, layout.innerLeft(), layout.titleY());

        int loaded = BlacklightMusicDirector.availableCueCount();
        MusicCue active = BlacklightMusicDirector.activeCue();
        ResourceLocation track = BlacklightMusicDirector.activeTrackLocation();
        Component moodText = active == null
                ? Component.translatable("music.blacklight.cmd.none")
                : Component.translatable(active.translationKey());
        String trackName = track == null ? "-" : track.getPath();
        Component rawStatus = !BlacklightMusicDirector.isAudioAudible(Minecraft.getInstance())
                ? Component.translatable("screen.blacklight.music.mc_muted_warning")
                : Component.translatable("screen.blacklight.music.status_bar",
                        loaded, MusicCue.values().length, moodText, trackName);
        String fittedStatus = BlacklightUi.fit(font, rawStatus.getString(), layout.innerWidth());
        int statusColor = (!BlacklightMusicDirector.isAudioAudible(Minecraft.getInstance()) || loaded == 0)
                ? 0xFFF08078 : 0xFFE6C8B8;
        g.drawString(font, fittedStatus, layout.innerLeft(), layout.statusY(), statusColor, false);

        String audHeader = BlacklightUi.fit(font,
                Component.translatable("screen.blacklight.music.audition_header").getString(),
                layout.innerWidth());
        g.drawString(font, audHeader, layout.innerLeft(), layout.auditionHeaderY(), 0xFFD8A89A, false);

        super.render(g, mouseX, mouseY, partialTick);
    }

    private static final class MusicSlider extends AbstractSliderButton {
        private final java.util.function.DoubleFunction<Component> labelFn;
        private final DoubleConsumer onApply;
        private final Runnable onReleaseSave;

        MusicSlider(int x, int y, int w, int h, double initial,
                    java.util.function.DoubleFunction<Component> labelFn,
                    DoubleConsumer onApply,
                    Runnable onReleaseSave) {
            super(x, y, w, h, labelFn.apply(initial), initial);
            this.labelFn = labelFn;
            this.onApply = onApply;
            this.onReleaseSave = onReleaseSave;
        }

        @Override
        protected void updateMessage() {
            setMessage(labelFn.apply(value));
        }

        @Override
        protected void applyValue() {
            onApply.accept(value);
        }

        @Override
        public void onRelease(double mouseX, double mouseY) {
            super.onRelease(mouseX, mouseY);
            if (onReleaseSave != null) {
                onReleaseSave.run();
            }
        }
    }
}
