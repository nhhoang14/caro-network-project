import { useState, type FormEvent } from "react";
import { validateAuth, type AuthField, type AuthFieldErrors } from "../lib/authValidation";
import type { useAuth } from "../hooks/useAuth";

type Props = {
  isOnline: boolean;
  login: ReturnType<typeof useAuth>["login"];
  onSuccess: (message: string) => void;
};

export default function AuthDialog({ isOnline, login, onSuccess }: Props) {
  const [authMode, setAuthMode] = useState<"login" | "register">("login");
  const [authUsername, setAuthUsername] = useState("");
  const [authPassword, setAuthPassword] = useState("");
  const [authPasswordConfirm, setAuthPasswordConfirm] = useState("");
  const [authBusy, setAuthBusy] = useState(false);
  const [authError, setAuthError] = useState("");
  const [authFieldErrors, setAuthFieldErrors] = useState<AuthFieldErrors>({});

  function switchMode(mode: "login" | "register") {
    setAuthMode(mode);
    setAuthError("");
    setAuthPasswordConfirm("");
    setAuthFieldErrors({});
  }
  function editAuthField(field: AuthField, value: string) {
    if (field === "username") setAuthUsername(value);
    else if (field === "password") setAuthPassword(value);
    else setAuthPasswordConfirm(value);
    setAuthFieldErrors({});
    setAuthError("");
  }

  async function submitAuth(event: FormEvent) {
    event.preventDefault();
    if (authBusy) return;
    if (isOnline) {
      setAuthError("Hãy rời phòng trước khi đổi tài khoản.");
      return;
    }
    const errors = validateAuth(authMode, authUsername, authPassword, authPasswordConfirm);
    setAuthFieldErrors(errors);
    const message = Object.values(errors)[0];
    if (message) {
      setAuthError(message);
      return;
    }
    setAuthBusy(true);
    setAuthError("");
    try {
      await login(authMode, authUsername, authPassword);
      onSuccess(authMode === "register" ? "Đã tạo tài khoản và đăng nhập." : "Đăng nhập thành công.");
    } catch (error) {
      const message = error instanceof Error ? error.message : "Không thể kết nối server.";
      setAuthError(message);
      if (/Tên tài khoản đã|Tên tài khoản cần/.test(message)) {
        setAuthFieldErrors({ username: message });
      } else if (/Mật khẩu cần/.test(message)) {
        setAuthFieldErrors({ password: message });
      } else if (/Tên tài khoản hoặc mật khẩu không đúng/.test(message)) {
        setAuthFieldErrors({ username: message, password: message });
      }
    } finally {
      setAuthBusy(false);
    }
  }
  return (
    <>
      <div className="auth-tabs" role="group" aria-label="Chọn cách vào tài khoản">
        <button
          className={authMode === "login" ? "active" : ""}
          onClick={() => switchMode("login")}
          type="button"
        >
          Đăng nhập
        </button>
        <button
          className={authMode === "register" ? "active" : ""}
          onClick={() => switchMode("register")}
          type="button"
        >
          Tạo tài khoản
        </button>
      </div>
      <form className="auth-form" onSubmit={submitAuth} noValidate>
        <label htmlFor="auth-username">Tên tài khoản</label>
        <input
          id="auth-username"
          value={authUsername}
          onChange={(event) => editAuthField("username", event.target.value)}
          aria-invalid={Boolean(authFieldErrors.username)}
          aria-describedby={authFieldErrors.username ? "auth-form-error" : undefined}
          autoComplete="username"
          minLength={3}
          maxLength={24}
          pattern="[A-Za-z0-9_]{3,24}"
          placeholder="Nhập tên tài khoản"
          required
        />
        <label htmlFor="auth-password">Mật khẩu</label>
        <input
          id="auth-password"
          type="password"
          value={authPassword}
          onChange={(event) => editAuthField("password", event.target.value)}
          aria-invalid={Boolean(authFieldErrors.password)}
          aria-describedby={authFieldErrors.password ? "auth-form-error" : undefined}
          autoComplete={authMode === "register" ? "new-password" : "current-password"}
          minLength={authMode === "register" ? 8 : undefined}
          placeholder="Nhập mật khẩu"
          required
        />
        {authMode === "register" && (
          <>
            <label htmlFor="auth-password-confirm">Nhập lại mật khẩu</label>
            <input
              id="auth-password-confirm"
              type="password"
              value={authPasswordConfirm}
              onChange={(event) => editAuthField("confirm", event.target.value)}
              aria-invalid={Boolean(authFieldErrors.confirm)}
              aria-describedby={authFieldErrors.confirm ? "auth-form-error" : undefined}
              autoComplete="new-password"
              minLength={8}
              placeholder="Nhập lại mật khẩu"
              required
            />
          </>
        )}
        {authError && (
          <p id="auth-form-error" className="auth-error" role="alert">
            {authError}
          </p>
        )}
        <button className="button primary full" type="submit" disabled={authBusy || isOnline}>
          {authBusy ? "Đang xử lý…" : authMode === "login" ? "Đăng nhập" : "Tạo tài khoản"}
        </button>
        {isOnline && <small>Rời phòng hiện tại để đổi tài khoản.</small>}
      </form>
    </>
  );
}
