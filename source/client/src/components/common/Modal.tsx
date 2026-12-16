import { useEffect, useId, useRef, type ReactNode } from "react";
import { Icon } from "./Icon";

type Props = {
  title: string;
  size?: "compact" | "medium" | "wide";
  children: ReactNode;
  onClose?: () => void;
};

export default function Modal({ title, size, children, onClose }: Props) {
  const titleId = useId();
  const container = useRef<HTMLElement>(null);
  const close = useRef(onClose);
  useEffect(() => {
    close.current = onClose;
  }, [onClose]);
  useEffect(() => {
    const modal = container.current;
    const previous = document.activeElement as HTMLElement | null;

    const focusable = () => [
      ...(modal?.querySelectorAll<HTMLElement>(
        "button:not(:disabled), input:not(:disabled), select, a[href]",
      ) || []),
    ];
    if (!modal?.contains(document.activeElement)) focusable()[0]?.focus();
    function keyboard(event: KeyboardEvent) {
      if (event.key === "Escape") close.current?.();
      if (event.key === "Tab") {
        const items = focusable(),
          first = items[0],
          last = items.at(-1);
        if (event.shiftKey && document.activeElement === first) {
          event.preventDefault();
          last?.focus();
        } else if (!event.shiftKey && document.activeElement === last) {
          event.preventDefault();
          first?.focus();
        }
      }
    }
    document.addEventListener("keydown", keyboard);
    return () => {
      document.removeEventListener("keydown", keyboard);
      previous?.focus();
    };
  }, []);
  return (
    <div
      className="modal-backdrop"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onClose?.();
      }}
    >
      <section
        className={`modal ${size ? "modal-" + size : ""}`}
        ref={container}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
      >
        <div className={onClose ? "modal-heading" : "modal-header"}>
          <h2 id={titleId}>{title}</h2>
          {onClose && (
            <button type="button" className="icon-button" aria-label="Đóng" onClick={onClose}>
              <Icon name="close" />
            </button>
          )}
        </div>
        {children}
      </section>
    </div>
  );
}
