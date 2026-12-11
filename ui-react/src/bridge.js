export function isAndroid() {
  return Boolean(window.FastETS && window.FastETS.call);
}

export function isDesktop() {
  return Boolean(
    (window.pywebview && window.pywebview.api) ||
      (window.FastETS && window.FastETS.call)
  );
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
  if (api && typeof api[name] === "function") {
    try {
      return await api[name](...args);
    } catch (error) {
      return { ok: false, message: String((error && error.message) || error) };
    }
  }
  if (window.FastETS && typeof window.FastETS.call === "function") {
    try {
      return await window.FastETS.call(name, ...args);
    } catch (error) {
      return { ok: false, message: String((error && error.message) || error) };
    }
  }
  return { ok: false, message: "未连接到 FastETS 桥接，请用 FastETS 客户端启动" };
}
