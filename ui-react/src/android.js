const android = window.FastETSAndroid;
const pending = new Map();
let seq = 0;

window.__fastetsResolve = (id, json) => {
  const request = pending.get(id);
  if (!request) return;
  pending.delete(id);
  clearTimeout(request.timer);
  try {
    request.resolve(JSON.parse(json));
  } catch (error) {
    request.reject(error);
  }
};

if (android && typeof android.invoke === "function") {
  window.FastETS = {
    call(name, ...args) {
      return new Promise((resolve, reject) => {
        seq += 1;
        const id = seq;
        const timer = setTimeout(() => {
          pending.delete(id);
          reject(new Error("手机端操作超时"));
        }, 180000);
        pending.set(id, { resolve, reject, timer });
        try {
          android.invoke(id, name, JSON.stringify(args));
        } catch (error) {
          pending.delete(id);
          clearTimeout(timer);
          reject(error);
        }
      });
    },
  };

  if (typeof android.copyText === "function") {
    try {
      Object.defineProperty(navigator, "clipboard", {
        configurable: true,
        value: {
          writeText(text) {
            android.copyText(String(text));
            return Promise.resolve();
          },
        },
      });
    } catch (error) {
      // Older WebViews keep the native clipboard implementation.
    }
  }
}
