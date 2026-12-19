package dev.donutdopamine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

/**
 * Plays vanilla sounds by id (so there are no compile-time sound constants to break between versions),
 * optionally delayed so several sounds can be stacked into a little jingle.
 */
final class Sfx {
	private Sfx() {}

	private record Pending(long at, String id, float pitch) {}

	private static final Map<String, SoundEvent> CACHE = new HashMap<>();
	private static final List<Pending> QUEUE = new ArrayList<>();

	static void play(String id, float pitch, int delayMs) {
		if (!Config.get().sounds) {
			return;
		}
		if (delayMs <= 0) {
			playNow(id, pitch);
			return;
		}
		synchronized (QUEUE) {
			QUEUE.add(new Pending(System.currentTimeMillis() + delayMs, id, pitch));
		}
	}

	/** Called every frame by the effect engine to release delayed sounds. */
	static void update() {
		List<Pending> due = null;
		long now = System.currentTimeMillis();
		synchronized (QUEUE) {
			if (QUEUE.isEmpty()) {
				return;
			}
			for (int i = QUEUE.size() - 1; i >= 0; i--) {
				Pending p = QUEUE.get(i);
				if (p.at() <= now) {
					if (due == null) {
						due = new ArrayList<>();
					}
					due.add(p);
					QUEUE.remove(i);
				}
			}
		}
		if (due != null) {
			for (Pending p : due) {
				playNow(p.id(), p.pitch());
			}
		}
	}

	static void clear() {
		synchronized (QUEUE) {
			QUEUE.clear();
		}
	}

	private static void playNow(String id, float pitch) {
		try {
			SoundEvent ev = CACHE.get(id);
			if (ev == null) {
				ev = make(id);
				if (ev == null) {
					return;
				}
				CACHE.put(id, ev);
			}
			float p = Math.max(0.5f, Math.min(2.0f, pitch));
			Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(ev, p));
		} catch (Exception e) {
			// Audio must never be able to crash or break the game.
		}
	}

	private static SoundEvent make(String id) {
		try {
			int i = id.indexOf(':');
			Identifier ident = i < 0
				? Identifier.withDefaultNamespace(id)
				: Identifier.fromNamespaceAndPath(id.substring(0, i), id.substring(i + 1));
			return SoundEvent.createVariableRangeEvent(ident);
		} catch (Exception e) {
			return null;
		}
	}
}
