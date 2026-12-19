
"use strict";

// ==================================================
// 1. Paper import
// ==================================================

const form = document.getElementById("paper-form");
const input = document.getElementById("paper-id");
const button = document.getElementById("download-button");
const result = document.getElementById("result");
const readLink = document.getElementById("read-link");

form.addEventListener("submit", (event) => {
    event.preventDefault();
    downloadPaper();
});

input.addEventListener("input", () => {
    readLink.hidden = true;
    result.textContent = "";
    result.className = "";
});

async function downloadPaper() {
    if (button.disabled) {
        return;
    }

    const id = input.value.trim();
    readLink.hidden = true;
    result.className = "";

    // The current backend accepts modern arXiv IDs as query parameters.
    if (!/^\d{4}\.\d{4,5}(v\d+)?$/.test(id)) {
        result.textContent = "Invalid arXiv paper ID.";
        result.className = "error";
        return;
    }

    input.readOnly = true;
    button.disabled = true;
    button.textContent = "Importing...";
    result.textContent = "Downloading paper...";

    try {
        const response = await fetch(
            `/paper/download?id=${encodeURIComponent(id)}`,
            { method: "POST" }
        );

        // PaperController returns a plain String rather than JSON.
        const message = await response.text();

        if (!response.ok) {
            throw new Error(`Import failed: HTTP ${response.status}`);
        }

        result.textContent = message.trim() || "Paper imported.";
        result.className = "success";
        readLink.href = `/paper/read?id=${encodeURIComponent(id)}`;
        readLink.hidden = false;

    } catch (error) {
        result.textContent = error.message;
        result.className = "error";
        console.error("Paper import failed:", error);

    } finally {
        input.readOnly = false;
        button.disabled = false;
        button.textContent = "Import paper";
    }
}

// ==================================================
// 2. Arc carousel: geometry, animation and inertia
// ==================================================

const stage = document.getElementById("arc-stage");
const cards = [...stage.querySelectorAll(".arc-card")];
const reducedMotion = window.matchMedia("(prefers-reduced-motion: reduce)");

const AUTO_SPEED = 0.20;       // radians per second
const DAMPING = 2.4;          // exponential velocity decay
const MAX_SPEED = 3.5;
const ANGLE_STEP = 0.40;
const CYCLE = cards.length * ANGLE_STEP;

let phase = 0;
let velocity = AUTO_SPEED;
let radius = 280;
let centerX = 0;
let centerY = 12;
let lastFrame = null;
let frameId = null;
let drag = null;
let hovering = false;
let focused = false;

function clamp(value, min, max) {
    return Math.min(max, Math.max(min, value));
}

function wrapAngle(angle) {
    return ((angle + CYCLE / 2) % CYCLE + CYCLE) % CYCLE - CYCLE / 2;
}

function resizeArc() {
    centerX = stage.clientWidth / 2;
    radius = clamp(stage.clientWidth * 0.55, 200, 400);
    centerY = stage.clientWidth < 480 ? 8 : 12;
    renderArc();
}

function renderArc() {
    cards.forEach((card, index) => {
        const angle = wrapAngle(phase + index * ANGLE_STEP);
        const distance = Math.abs(angle);

        // Circular arc: x = R sin(a), y = R (1 - cos(a)).
        const x = centerX + radius * Math.sin(angle);
        const y = centerY + radius * 0.25 * (1 - Math.cos(angle));

        const scale = 1 - 0.14 * clamp(distance / 1.3, 0, 1);
        const opacity = clamp((1.5 - distance) / 0.35, 0, 1);

        card.style.transform =
            `translate3d(${x - 50}px, ${y}px, 0) scale(${scale})`;

        card.style.opacity = String(opacity);

        card.style.zIndex =
            String(Math.round(100 - distance * 30));
    });
}

function animate(timestamp) {
    if (lastFrame === null) {
        lastFrame = timestamp;
    }

    const dt = Math.min((timestamp - lastFrame) / 1000, 0.05);

    lastFrame = timestamp;

    if (!drag && !reducedMotion.matches) {
        const target = hovering || focused ? 0 : AUTO_SPEED;

        velocity = target
            + (velocity - target) * Math.exp(-DAMPING * dt);

        phase = wrapAngle(phase + velocity * dt);
    }

    renderArc();

    frameId = requestAnimationFrame(animate);
}

function syncMotion() {
    if (reducedMotion.matches) {
        if (frameId !== null) {
            cancelAnimationFrame(frameId);
            frameId = null;
        }

        velocity = 0;
        renderArc();
        return;
    }

    if (frameId === null) {
        lastFrame = null;
        frameId = requestAnimationFrame(animate);
    }
}

// ==================================================
// 3. Pointer and keyboard interaction
// ==================================================

stage.addEventListener("pointerenter", () => {
    hovering = true;
});

stage.addEventListener("pointerleave", () => {
    hovering = false;
});

stage.addEventListener("focus", () => {
    focused = true;
});

stage.addEventListener("blur", () => {
    focused = false;
});

stage.addEventListener("pointerdown", (event) => {
    if (drag || !event.isPrimary || event.button !== 0) {
        return;
    }

    drag = {
        pointerId: event.pointerId,
        x: event.clientX,
        time: performance.now(),
        velocity: 0
    };

    velocity = 0;

    stage.setPointerCapture(event.pointerId);
    stage.classList.add("is-dragging");
});

stage.addEventListener("pointermove", (event) => {
    if (!drag || event.pointerId !== drag.pointerId) {
        return;
    }

    const now = performance.now();

    const dt = Math.max(
        (now - drag.time) / 1000,
        0.001
    );

    const delta = (event.clientX - drag.x) / radius;

    phase = wrapAngle(phase + delta);

    drag.velocity = 0.65 * drag.velocity
        + 0.35 * delta / dt;

    drag.x = event.clientX;
    drag.time = now;

    renderArc();
});

function endDrag(event) {
    if (!drag || event.pointerId !== drag.pointerId) {
        return;
    }

    const recent = performance.now() - drag.time < 100;

    velocity = recent
    && event.type === "pointerup"
    && !reducedMotion.matches
        ? clamp(drag.velocity, -MAX_SPEED, MAX_SPEED)
        : 0;

    const pointerId = drag.pointerId;

    drag = null;

    stage.classList.remove("is-dragging");

    if (stage.hasPointerCapture(pointerId)) {
        stage.releasePointerCapture(pointerId);
    }
}

stage.addEventListener("pointerup", endDrag);
stage.addEventListener("pointercancel", endDrag);
stage.addEventListener("lostpointercapture", endDrag);

stage.addEventListener("keydown", (event) => {
    if (event.key !== "ArrowLeft" && event.key !== "ArrowRight") {
        return;
    }

    event.preventDefault();

    const direction = event.key === "ArrowLeft" ? -1 : 1;

    phase = wrapAngle(phase + direction * ANGLE_STEP);

    renderArc();
});

new ResizeObserver(resizeArc).observe(stage);

reducedMotion.addEventListener("change", syncMotion);

resizeArc();
syncMotion();
