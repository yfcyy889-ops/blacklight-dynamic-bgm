package io.blacklight.music;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Registers situational soundtrack SoundEvents for Blacklight's dynamic music director.
 * Actual .ogg music streams are provided by external resource packs.
 */
public final class ModMusicSounds {
    private static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(Registries.SOUND_EVENT, BlacklightMusicAddonMod.SOUND_NAMESPACE);
    private static final Map<MusicCue, Supplier<SoundEvent>> EVENTS = new EnumMap<>(MusicCue.class);

    static {
        for (MusicCue cue : MusicCue.values()) {
            EVENTS.put(cue, SOUNDS.register(cue.eventPath(), () -> SoundEvent.createVariableRangeEvent(cue.location())));
        }
    }

    private ModMusicSounds() {}

    public static void register(IEventBus modBus) {
        SOUNDS.register(modBus);
    }

    public static SoundEvent event(MusicCue cue) {
        return EVENTS.get(cue).get();
    }
}
