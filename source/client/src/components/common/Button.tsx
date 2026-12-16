import type { ComponentProps } from "react";

type Props = ComponentProps<"button"> & {
  variant?: "primary" | "secondary" | "danger" | "white";
  full?: boolean;
};

export default function Button({ variant = "primary", full, className, type = "button", ...props }: Props) {
  return (
    <button
      {...props}
      type={type}
      className={["button", variant, full && "full", className].filter(Boolean).join(" ")}
    />
  );
}
