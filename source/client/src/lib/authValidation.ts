export type AuthField = "username" | "password" | "confirm";
export type AuthFieldErrors = Partial<Record<AuthField, string>>;

export function validateAuth(
  mode: "login" | "register",
  username: string,
  password: string,
  confirmation: string,
): AuthFieldErrors {
  const errors: AuthFieldErrors = {};
  if (!username.trim()) {
    errors.username = "Vui lòng nhập tên tài khoản.";
  } else if (!/^[A-Za-z0-9_]{3,24}$/.test(username.trim())) {
    errors.username = "Tên tài khoản cần 3–24 ký tự: chữ, số hoặc dấu gạch dưới.";
  }
  if (!password) {
    errors.password = "Vui lòng nhập mật khẩu.";
  } else if (mode === "register" && password.length < 8) {
    errors.password = "Mật khẩu cần ít nhất 8 ký tự.";
  } else if (mode === "register" && new TextEncoder().encode(password).length > 72) {
    errors.password = "Mật khẩu không được vượt quá 72 byte.";
  }
  if (mode === "register") {
    if (!confirmation) {
      errors.confirm = "Vui lòng nhập lại mật khẩu.";
    } else if (confirmation !== password) {
      errors.confirm = "Mật khẩu nhập lại không khớp.";
    }
  }
  return errors;
}
