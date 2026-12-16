import { useEffect, useState } from "react";

// Derive time from the server deadline, including after a background tab resumes.
export function useGameTimer(deadline: number | null, clockOffset: number) {
  const [now, setNow] = useState(Date.now);

  useEffect(() => {
    if (deadline === null) return;
    const end = deadline - clockOffset;
    let timer: ReturnType<typeof setTimeout>;
    function tick() {
      const time = Date.now();
      setNow(time);
      const remaining = end - time;
      if (remaining > 0) timer = setTimeout(tick, remaining % 1000 || 1000);
    }
    tick();
    return () => clearTimeout(timer);
  }, [deadline, clockOffset]);

  return now + clockOffset;
}
