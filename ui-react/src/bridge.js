export function isDesktop() {
  return Boolean(window.pywebview && window.pywebview.api);
}

export function whenReady() {
  return new Promise((resolve) => {
    if (isDesktop()) return resolve();
    const done = () => resolve();
    window.addEventListener("pywebviewready", done, { once: true });
    setTimeout(done, 1200);
  });
}

export async function call(name, ...args) {
  const api = window.pywebview && window.pywebview.api;
  if (!api || typeof api[name] !== "function") {
    return { ok: false, message: "未连接到桌面桥接，请用 FastETS 启动" };
  }
  try {
    return await api[name](...args);
  } catch (error) {
    return { ok: false, message: String((error && error.message) || error) };
  }
}
