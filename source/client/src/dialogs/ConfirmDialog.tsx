import type { ReactNode } from "react";
import Button from "../components/common/Button";

type Props = {
  children: ReactNode;
  accept: string;
  decline: string;
  danger?: boolean;
  respond: (accepted: boolean) => void;
};

export default function ConfirmDialog({ children, accept, decline, danger, respond }: Props) {
  return (
    <>
      <p className={danger ? "modal-description" : "offer-description"}>{children}</p>
      <div className={danger ? "confirm-actions" : "modal-actions"}>
        <Button variant="secondary" onClick={() => respond(false)}>
          {decline}
        </Button>
        <Button variant={danger ? "danger" : "primary"} onClick={() => respond(true)}>
          {accept}
        </Button>
      </div>
    </>
  );
}
