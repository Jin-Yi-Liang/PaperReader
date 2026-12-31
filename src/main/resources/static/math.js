// The persisted offsets refer to UTF-16 in the original block, never KaTeX's DOM.
function typeset(tex, displayMode = false) {
  if (!tex || tex.length > 12000) return null
  try {
    // arXiv LaTeX can use the xcolor RGB syntax; only adapt the render string.
    const renderTex = tex.replace(
      /\\(color|textcolor)\s*\[rgb\]\s*\{\s*(\d*\.?\d+)\s*,\s*(\d*\.?\d+)\s*,\s*(\d*\.?\d+)\s*\}/g,
      (original, command, red, green, blue) => {
        const rgb = [red, green, blue].map(Number)
        if (!rgb.every(channel => Number.isFinite(channel) && channel >= 0 && channel <= 1)) return original
        const hex = rgb.map(channel => Math.round(channel * 255).toString(16).padStart(2, '0')).join('')
        return '\\' + command + '{#' + hex + '}'
      },
    )
    return katex.renderToString(renderTex, {
      displayMode,
      // KaTeX lacks small caps and the LaTeX ogonek accent. Keep the text and accent.
      macros: { '\\textsc': '\\text{#1}', '\\k': '\\text{#1\\char"0328}' },
      trust: false,
      throwOnError: true,
      strict: 'ignore',
      maxSize: 12,
      maxExpand: 600,
    })
  } catch {
    return null
  }
}

// Single-dollar math needs tight delimiters; a price such as $10 cannot close it.
const mathTokens = /\\\[([\s\S]+?)\\\]|\\\(([\s\S]+?)\\\)|\$\$([\s\S]+?)\$\$|(?<![\\$])\$(?![\s$])((?:\\[^\n]|[^\\\n$])+?)(?<!\s)\$(?![\d$])/g

function renderFormula(match, inlineOnly = false) {
  const display = !inlineOnly && !!(match[1] || match[3])
  return typeset(match[1] ?? match[2] ?? match[3] ?? match[4], display) ?? esc(match[0])
}

function mathProse(value, inlineOnly = false) {
  const text = String(value ?? '')
  let html = '',
    cursor = 0
  for (const m of text.matchAll(mathTokens)) {
    html += esc(text.slice(cursor, m.index))
    html += renderFormula(m, inlineOnly)
    cursor = m.index + m[0].length
  }
  return html + esc(text.slice(cursor))
}

// Tabs and tooltips need a single plain-text copy. Keep TeX for stacked notation
// such as fractions, where reading the positioned glyphs in DOM order changes meaning.
function mathTitle(value) {
  const html = mathProse(value, true)
  const copy = document.createElement('span')
  copy.innerHTML = html
  for (const math of copy.querySelectorAll('.katex')) {
    const source = math.querySelector('annotation')
    const stacked = math.querySelector('.vlist-t, svg')
    math.replaceWith((stacked && source ? source : math.querySelector('.katex-html')).textContent)
  }
  return { html, text: copy.textContent }
}

function sourceHtml(block, start = 0, end = block.text.length) {
  let html = '',
    cursor = start
  for (const f of block.formulas || []) {
    if (f.start < cursor || f.end > end || block.text.slice(f.start, f.end) !== f.text) continue
    const formula = typeset(f.renderTex ?? f.text, block.kind === 'math')
    if (!formula) continue
    html += esc(block.text.slice(cursor, f.start))
    html += `<span class="source-formula" data-start="${f.start}" data-end="${f.end}" title="${esc(f.text)}">${formula}</span>`
    cursor = f.end
  }
  return html + esc(block.text.slice(cursor, end))
}

// Each direct child is either plain text or one indivisible formula.
function sourceOffset(root, node, offset, end) {
  let pos = 0
  for (const [i, child] of root.childNodes.entries()) {
    if (root === node && offset === i) return pos
    if (child.nodeType === Node.TEXT_NODE) {
      if (node === child) return pos + offset
      pos += child.length
    } else {
      if (child.contains(node)) return Number(end ? child.dataset.end : child.dataset.start)
      pos = Number(child.dataset.end)
    }
  }
  return pos
}

function sourcePoint(root, offset, end) {
  if (!root || offset < 0) return
  let pos = 0
  for (const [i, child] of root.childNodes.entries()) {
    if (child.nodeType === Node.TEXT_NODE) {
      if (offset <= pos + child.length) return [child, offset - pos]
      pos += child.length
    } else {
      if (offset === pos) return [root, i]
      pos = Number(child.dataset.end)
      if (offset <= pos) return [root, offset === pos || end ? i + 1 : i]
    }
  }
}
