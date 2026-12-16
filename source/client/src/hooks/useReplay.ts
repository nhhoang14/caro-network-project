import { useCallback, useEffect, useState } from "react";

export function useReplay(moveCount: number, live = false, initialStep: number | null = null) {
  const [step, setStep] = useState(initialStep);
  const [playing, setPlaying] = useState(false);

  const selectStep = useCallback((next: number | null) => {
    setPlaying(false);
    setStep(next);
  }, []);

  useEffect(() => {
    if (live) selectStep(null);
  }, [live, moveCount, selectStep]);

  useEffect(() => {
    if (!playing || step === null) return;
    if (step >= moveCount) {
      setPlaying(false);
      return;
    }
    const timer = setTimeout(() => {
      if (live && step + 1 >= moveCount) selectStep(null);
      else setStep(step + 1);
    }, 650);
    return () => clearTimeout(timer);
  }, [live, playing, step, moveCount, selectStep]);

  function togglePlay() {
    if (!moveCount) return;
    if (!playing && (step === null || step >= moveCount)) setStep(0);
    setPlaying(!playing);
  }
  return { step, playing, selectStep, togglePlay };
}
