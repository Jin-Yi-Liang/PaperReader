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
    // A TeX table-of-contents entry is metadata. Let TeX consume its three balanced arguments.
    const preamble = renderTex.includes('\\addcontentsline') ? '\\def\\addcontentsline#1#2#3{}' : ''
    return katex.renderToString(preamble + renderTex, {
      displayMode,
      // KaTeX lacks small caps and the LaTeX ogonek accent. Keep the text and accent.
      macros: { '\\textsc': '\\text{#1}', '\\k': '\\text{#1\\char"0328}', '\\mathds': '\\mathbb' },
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

function referenceUrl(value) {
  if (typeof value !== 'string' || !/^https?:\/\//i.test(value)) return null
  try {
    const url = new URL(value)
    return url.username || url.password ? null : url.href
  } catch {
    return null
  }
}

// Split only the reading surface into selectable runs. Quotes, chat and the
// chapter list also use sourceHtml, but must never contain nested navigation.
function readingHtml(block, start = 0, end = block.text.length) {
  if (!block.links?.length && !block.layout?.length) return sourceHtml(block, start, end)
  function run(from, to, attrs = '') {
    if (from >= to) return ''
    const tag = attrs ? 'a' : 'span'
    return `<${tag} data-from="${from}" data-to="${to}"${attrs}>${sourceHtml(block, from, to)}</${tag}>`
  }
  let html = '', cursor = start
  for (const link of block.links || []) {
    if (link.start >= end) break
    const from = Math.max(cursor, link.start), to = Math.min(end, link.end)
    if (from >= to) continue
    let attrs
    if (Number.isInteger(link.block) && link.block >= 0) {
      attrs = ` href="#block${link.block}" data-block="${link.block}" data-offset="${Number(link.offset || 0)}" title="跳转到引用位置"`
    } else {
      const url = referenceUrl(link.url)
      if (!url) continue
      attrs = ` href="${esc(url)}" target="_blank" rel="noopener noreferrer" title="在新标签页打开 ${esc(url)}"`
    }
    html += run(cursor, from) + run(from, to, ' class="paper-ref"' + attrs)
    cursor = to
  }
  return html + run(cursor, end)
}

// Render only known roles. Each text run refers back to its absolute block offsets.
// In particular a literal "|" in a cell must never be mistaken for a column break.
function layoutHtml(block) {
  const run = (start, end) => readingHtml(block, start, end)
  function render(part) {
    const { type, start, end, children = [] } = part
    let content = '', cursor = start
    const grid = ['table', 'equation', 'thead', 'tbody', 'tfoot', 'tr', 'shadedRow'].includes(type)
    for (const child of children) {
      if (!grid) content += run(cursor, child.start)
      content += render(child)
      cursor = child.end
    }
    if (!grid) content += run(cursor, end)
    // Preserve color-coded algorithm steps. Reject arbitrary declarations and keep
    // light foregrounds readable on the reader's white page.
    if (part.foreground || part.background) {
      const hex = /^#[\da-f]{6}$/i
      const fg = hex.test(part.foreground) ? `color:color-mix(in srgb, ${part.foreground} 75%, var(--ink));` : ''
      const bg = hex.test(part.background) ? `background:${part.background};` : ''
      content = `<span style="${fg}${bg}">${content}</span>`
    }
    switch (type) {
      case 'table':
      case 'equation':
        return `<div class="paper-scroll" tabindex="0"><table class="paper-${type}">${content}</table></div>`
      case 'thead': case 'tbody': case 'tfoot': case 'tr':
      case 'strong': case 'em': case 'code': case 'sub': case 'sup':
        return `<${type}>${content}</${type}>`
      case 'shadedRow': return `<tr class="shaded">${content}</tr>`
      case 'th': case 'td': case 'left': case 'right': case 'number': {
        const tag = type === 'th' ? 'th' : 'td'
        const cols = part.colspan ? ` colspan="${+part.colspan}"` : ''
        const rows = part.rowspan ? ` rowspan="${+part.rowspan}"` : ''
        return `<${tag} class="cell-${type}"${cols}${rows}>${content}</${tag}>`
      }
      case 'caption': return `<div class="paper-caption">${content}</div>`
      case 'tableCaption': return `<caption class="paper-caption">${content}</caption>`
      case 'algorithm': return `<section class="paper-algorithm">${content}</section>`
      case 'line': return `<div class="paper-line" style="--indent:${Number(part.indent || 0)}">${content}</div>`
      case 'lineNumber': return `<span class="line-number">${content}</span>`
      case 'muted': return `<span class="paper-muted">${content}</span>`
      default: return content
    }
  }
  return render({ start: 0, end: block.text.length, children: block.layout })
}

// Each run contains plain text and indivisible formulas. Old flat blocks are one run.
function sourceOffset(root, node, offset, end) {
  const el = node.nodeType === Node.ELEMENT_NODE ? node : node.parentElement
  const run = el.closest('[data-from]')
  if (run) root = run
  else if (root.matches('.structured, .referenced')) {
    // Chrome can place a selection endpoint between rows or at a cell boundary.
    const boundary = document.createRange()
    boundary.setStart(node, offset)
    const runs = [...root.querySelectorAll('[data-from]')]
    const next = runs.findIndex(r => boundary.comparePoint(r, 0) > 0)
    if (!runs.length) return 0
    if (next < 0) return +runs.at(-1).dataset.to
    return end && next ? +runs[next - 1].dataset.to : +runs[next].dataset.from
  }
  let pos = Number(root.dataset.from || 0)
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
  if (root.matches('.structured, .referenced')) {
    const runs = [...root.querySelectorAll('[data-from]')]
    // Existing highlights may start or end in a now invisible column separator.
    const run = end
      ? runs.findLast(r => +r.dataset.from < offset) || runs[0]
      : runs.find(r => +r.dataset.to > offset) || runs.at(-1)
    if (!run) return
    root = run
    offset = Math.max(+root.dataset.from, Math.min(offset, +root.dataset.to))
  }
  let pos = Number(root.dataset.from || 0)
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
