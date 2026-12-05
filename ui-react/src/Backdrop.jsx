import { useEffect, useRef } from "react";

const BLOBS = [
  { color: "91,108,255", x: 0.22, y: 0.25, r: 0.55, sx: 0.9, sy: 0.7, p: 0.0 },
  { color: "52,209,191", x: 0.78, y: 0.2, r: 0.48, sx: 0.7, sy: 1.1, p: 1.7 },
  { color: "255,95,162", x: 0.65, y: 0.8, r: 0.5, sx: 1.1, sy: 0.8, p: 3.1 },
  { color: "255,184,76", x: 0.3, y: 0.85, r: 0.35, sx: 0.8, sy: 1.2, p: 4.4 },
];

export default function Backdrop() {
  const ref = useRef(null);

  useEffect(() => {
    const canvas = ref.current;
    const ctx = canvas.getContext("2d");
    let frame = 0;
    let time = 0;

    const resize = () => {
      const scale = Math.min(window.devicePixelRatio || 1, 2);
      canvas.width = Math.floor(window.innerWidth * scale);
      canvas.height = Math.floor(window.innerHeight * scale);
    };
    resize();
    window.addEventListener("resize", resize);

    const draw = () => {
      time += 0.004;
      const w = canvas.width;
      const h = canvas.height;
      ctx.fillStyle = "#070a16";
      ctx.fillRect(0, 0, w, h);
      const unit = Math.max(w, h);
      BLOBS.forEach((blob) => {
        const cx = w * (blob.x + Math.sin(time * blob.sx + blob.p) * 0.12);
        const cy = h * (blob.y + Math.cos(time * blob.sy + blob.p) * 0.1);
        const radius = unit * blob.r;
        const gradient = ctx.createRadialGradient(cx, cy, 0, cx, cy, radius);
        gradient.addColorStop(0, `rgba(${blob.color},0.55)`);
        gradient.addColorStop(0.55, `rgba(${blob.color},0.16)`);
        gradient.addColorStop(1, `rgba(${blob.color},0)`);
        ctx.fillStyle = gradient;
        ctx.beginPath();
        ctx.arc(cx, cy, radius, 0, Math.PI * 2);
        ctx.fill();
      });
      frame = requestAnimationFrame(draw);
    };
    draw();

    return () => {
      cancelAnimationFrame(frame);
      window.removeEventListener("resize", resize);
    };
  }, []);

  return (
    <canvas
      ref={ref}
      className="backdrop"
      data-glisse-backdrop=""
      aria-hidden="true"
    />
  );
}
