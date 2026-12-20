const stage = document.getElementById('arc-stage')
const cards = [...stage.querySelectorAll('.arc-card')]
const reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)')

const AUTO_SPEED = 0.2 // radians per second
const DAMPING = 2.4 // exponential velocity decay
const MAX_SPEED = 3.5
const ANGLE_STEP = 0.4
const CYCLE = cards.length * ANGLE_STEP

let phase = 0
let velocity = AUTO_SPEED
let radius = 280
let centerX = 0
let centerY = 12
let lastFrame = null
let frameId = null
let drag = null
let hovering = false
let focused = false

function clamp(value, min, max) {
  return Math.min(max, Math.max(min, value))
}

function wrapAngle(angle) {
  return ((((angle + CYCLE / 2) % CYCLE) + CYCLE) % CYCLE) - CYCLE / 2
}

function resizeArc() {
  centerX = stage.clientWidth / 2
  radius = clamp(stage.clientWidth * 0.55, 200, 400)
  centerY = stage.clientWidth < 480 ? 8 : 12
  renderArc()
}

function renderArc() {
  cards.forEach((card, index) => {
    const angle = wrapAngle(phase + index * ANGLE_STEP)
    const distance = Math.abs(angle)

    // Circular arc: x = R sin(a), y = R (1 - cos(a)).
    const x = centerX + radius * Math.sin(angle)
    const y = centerY + radius * 0.25 * (1 - Math.cos(angle))

    const scale = 1 - 0.14 * clamp(distance / 1.3, 0, 1)
    const opacity = clamp((1.5 - distance) / 0.35, 0, 1)

    card.style.transform = `translate3d(${x - 50}px, ${y}px, 0) scale(${scale})`

    card.style.opacity = String(opacity)

    card.style.zIndex = String(Math.round(100 - distance * 30))
  })
}

function animate(timestamp) {
  if (lastFrame === null) {
    lastFrame = timestamp
  }

  const dt = Math.min((timestamp - lastFrame) / 1000, 0.05)

  lastFrame = timestamp

  if (!drag && !reducedMotion.matches) {
    const target = hovering || focused ? 0 : AUTO_SPEED

    velocity = target + (velocity - target) * Math.exp(-DAMPING * dt)

    phase = wrapAngle(phase + velocity * dt)
  }

  renderArc()

  frameId = requestAnimationFrame(animate)
}

function syncMotion() {
  if (reducedMotion.matches || $('#showcase').hidden) {
    if (frameId !== null) {
      cancelAnimationFrame(frameId)
      frameId = null
    }

    velocity = 0
    renderArc()
    return
  }

  if (frameId === null) {
    lastFrame = null
    frameId = requestAnimationFrame(animate)
  }
}

// ==================================================
// 3. Pointer and keyboard interaction
// ==================================================

stage.addEventListener('pointerenter', () => {
  hovering = true
})

stage.addEventListener('pointerleave', () => {
  hovering = false
})

stage.addEventListener('focus', () => {
  focused = true
})

stage.addEventListener('blur', () => {
  focused = false
})

stage.addEventListener('pointerdown', (event) => {
  if (drag || !event.isPrimary || event.button !== 0) {
    return
  }

  drag = {
    pointerId: event.pointerId,
    x: event.clientX,
    time: performance.now(),
    velocity: 0,
  }

  velocity = 0

  stage.setPointerCapture(event.pointerId)
  stage.classList.add('is-dragging')
})

stage.addEventListener('pointermove', (event) => {
  if (!drag || event.pointerId !== drag.pointerId) {
    return
  }

  const now = performance.now()

  const dt = Math.max((now - drag.time) / 1000, 0.001)

  const delta = (event.clientX - drag.x) / radius

  phase = wrapAngle(phase + delta)

  drag.velocity = 0.65 * drag.velocity + (0.35 * delta) / dt

  drag.x = event.clientX
  drag.time = now

  renderArc()
})

function endDrag(event) {
  if (!drag || event.pointerId !== drag.pointerId) {
    return
  }

  const recent = performance.now() - drag.time < 100

  velocity =
    recent && event.type === 'pointerup' && !reducedMotion.matches
      ? clamp(drag.velocity, -MAX_SPEED, MAX_SPEED)
      : 0

  const pointerId = drag.pointerId

  drag = null

  stage.classList.remove('is-dragging')

  if (stage.hasPointerCapture(pointerId)) {
    stage.releasePointerCapture(pointerId)
  }
}

stage.addEventListener('pointerup', endDrag)
stage.addEventListener('pointercancel', endDrag)
stage.addEventListener('lostpointercapture', endDrag)

stage.addEventListener('keydown', (event) => {
  if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') {
    return
  }

  event.preventDefault()

  const direction = event.key === 'ArrowLeft' ? -1 : 1

  phase = wrapAngle(phase + direction * ANGLE_STEP)

  renderArc()
})

new ResizeObserver(resizeArc).observe(stage)

reducedMotion.addEventListener('change', syncMotion)

resizeArc()
syncMotion()

// Curves form the two edges of a folded sheet.
for (let i = 0; i < 62; i++) {
  const t = i / 61
  const curve = document.createElementNS('http://www.w3.org/2000/svg', 'path')
  curve.setAttribute(
    'd',
    `M ${30 + 182 * t} ${314 - 230 * t} C ${230 + 119 * t} ${60 + 75 * t} ${337 - 55 * t} ${518 - 340 * t} ${408 + 20 * t} ${370 - 255 * t} S ${555 + 90 * t} ${61 + 95 * t} ${725 - 140 * t} ${232 + 172 * t} C ${576 + 32 * t} ${193 + 85 * t} ${547 - 60 * t} ${490 - 96 * t} ${370 - 20 * t} ${445 - 129 * t} Q ${240 - 47 * t} ${331 - 222 * t} ${30 + 182 * t} ${314 - 230 * t}Z`,
  )
  curve.setAttribute('stroke', `hsl(${237 + 16 * t} 60% ${43 + 29 * t}%)`)
  $('#leaves').append(curve)
}
