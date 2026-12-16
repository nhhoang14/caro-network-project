import { useCallback, useEffect, useRef, useState } from "react";
import { loadStored, saveStored } from "../lib/storage";

export function useSound() {
  const [sound, setSound] = useState(() => loadStored("caro-sound", false));
  const audio = useRef<AudioContext | null>(null);
  useEffect(
    () => () => {
      void audio.current?.close();
    },
    [],
  );
  const beep = useCallback(() => {
    if (!sound) return;
    try {
      audio.current ??= new AudioContext();
      void audio.current.resume();
      const oscillator = audio.current.createOscillator(),
        gain = audio.current.createGain();
      oscillator.type = "sine";
      oscillator.frequency.value = 510;
      gain.gain.setValueAtTime(0.06, audio.current.currentTime);
      gain.gain.exponentialRampToValueAtTime(0.001, audio.current.currentTime + 0.1);
      oscillator.connect(gain);
      gain.connect(audio.current.destination);
      oscillator.start();
      oscillator.stop(audio.current.currentTime + 0.1);
    } catch {
      /* audio unavailable */
    }
  }, [sound]);
  function toggleSound() {
    saveStored("caro-sound", !sound);
    setSound(!sound);
  }
  return { sound, toggleSound, beep };
}
