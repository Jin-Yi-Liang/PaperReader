// Project PDF.js text positions onto the PDFBox text used for validation and old annotations.
// Preserve UTF-16 offsets even when one engine expands ligatures or omits whitespace.
function compactText(text) {
  let value = '',
    start = [],
    end = [],
    offset = 0
  for (const ch of text) {
    const token = ch.normalize('NFKC').replace(/[\s\u00ad]/gu, '')
    for (let j = 0; j < token.length; j++) {
      start.push(offset)
      end.push(offset + ch.length)
    }
    value += token
    offset += ch.length
  }
  return { value, start, end }
}
function projectRange(from, to, first, last) {
  let a = from.start.findIndex((x) => x >= first),
    b = from.end.findLastIndex((x) => x <= last) + 1
  if (a < 0 || a >= b) return
  let position = a
  if (from.value !== to.value) {
    // Accept only a uniquely aligned piece of text in BOTH representations.
    position = -1
    for (let n of [0, 4, 12, 32, 96]) {
      let candidates = new Set()
      for (let [left, right] of [
        [n, n],
        [n, 0],
        [0, n],
      ]) {
        const lo = Math.max(0, a - left),
          hi = Math.min(from.value.length, b + right)
        const fragment = from.value.slice(lo, hi)
        const hit = to.value.indexOf(fragment)
        if (
          hit >= 0 &&
          to.value.lastIndexOf(fragment) === hit &&
          from.value.indexOf(fragment) === lo &&
          from.value.lastIndexOf(fragment) === lo
        )
          candidates.add(hit + a - lo)
      }
      if (candidates.size > 1) return
      if (candidates.size) {
        position = [...candidates][0]
        break
      }
    }
  }
  const end = position + b - a
  if (
    position < 0 ||
    to.start[position] === to.start[position - 1] ||
    to.end[end - 1] === to.end[end]
  )
    return
  return [to.start[position], to.end[end - 1]]
}
function pdfMapping(layer, source) {
  const nodes = []
  let visible = ''
  for (const span of layer.querySelectorAll('span')) {
    const node = span.firstChild
    if (!node || node.nodeType !== Node.TEXT_NODE) continue
    nodes.push({ node, start: visible.length, end: visible.length + node.length })
    visible += node.data
  }
  const rendered = compactText(visible),
    original = compactText(source)
  return {
    capture(r) {
      const lo = nodes.find((v) => v.node === r.startContainer),
        hi = nodes.find((v) => v.node === r.endContainer)
      if (!lo || !hi) return
      return projectRange(rendered, original, lo.start + r.startOffset, hi.start + r.endOffset)
    },
    range(a) {
      const offsets = projectRange(original, rendered, a.start, a.end)
      if (!offsets) return
      const [start, end] = offsets
      const lo = nodes.find((v) => v.end > start),
        hi = nodes.find((v) => v.end >= end)
      if (!lo || !hi) return
      const r = new Range()
      r.setStart(lo.node, start - lo.start)
      r.setEnd(hi.node, end - hi.start)
      return r
    },
  }
}

let pdfReader
function pdfPage(b, i) {
  return `<div class="block pdf-page" id="block${i}" data-index="${i}" aria-label="第 ${i + 1} 页">
    <div class="pins"></div><div class="surface"><span class="loading">第 ${i + 1} 页</span></div></div>`
}
function pdfBar(count) {
  return `<div class="pdfbar">
  <div>${glyph('prevPage', 'prev', '上一页')}<input id="pageNo" type="number" min="1" max="${count}" value="1" aria-label="页码"><small>/ ${count}</small>${glyph('nextPage', 'next', '下一页')}</div>
  <div>${glyph('zoomOut', 'minus', '缩小')}<button id="zoom" title="恢复默认缩放">100%</button>${glyph('zoomIn', 'add', '放大') + glyph('fit', 'fit', '适合窗口宽度')}</div>
  <div>${btn('translatePage', '翻译本页', 'subtle', 'translate') + btn('cropPage', '框选图表', 'subtle', 'crop') + glyph('pdfView', 'external', '浏览器查看原件')}</div>
  </div>`
}
async function pdfDestination(doc, target) {
  const dest = typeof target === 'string' ? await doc.getDestination(target) : target
  if (!Array.isArray(dest) || !dest.length) return
  const block = Number.isInteger(dest[0]) ? dest[0] : await doc.getPageIndex(dest[0])
  if (!Number.isInteger(block) || block < 0 || block >= doc.numPages) return
  const mode = dest[1]?.name
  const y = { XYZ: dest[3], FitR: dest[5], FitH: dest[2], FitBH: dest[2] }[mode]
  if (!Number.isFinite(y)) return { block, ratio: 0 }
  const page = await doc.getPage(block + 1)
  const viewport = page.getViewport({ scale: 1 })
  const x = ['XYZ', 'FitR'].includes(mode) && Number.isFinite(dest[2]) ? dest[2] : page.view[0]
  return { block, ratio: clamp(viewport.convertToViewportPoint(x, y)[1] / viewport.height, 0, 1) }
}

function pdfLinks(doc, items, viewport, layer) {
  const surface = layer.parentElement
  const links = []
  for (const item of items) {
    const { rect, dest } = item
    // The display intent filters NoView but can still return annotations with the Hidden flag.
    if (item.subtype !== 'Link' || item.hidden || (item.annotationFlags & 2)) continue
    if (rect?.length !== 4 || !rect.every?.(Number.isFinite)) continue
    const [x1, y1] = viewport.convertToViewportPoint(rect[0], rect[1])
    const [x2, y2] = viewport.convertToViewportPoint(rect[2], rect[3])
    const left = Math.max(0, Math.min(x1, x2) / viewport.width)
    const right = Math.min(1, Math.max(x1, x2) / viewport.width)
    const top = Math.max(0, Math.min(y1, y2) / viewport.height)
    const bottom = Math.min(1, Math.max(y1, y2) / viewport.height)
    if (left >= right || top >= bottom) continue
    const link = document.createElement('a')
    if (typeof dest === 'string' || Array.isArray(dest)) {
      link.href = '#'
      link.title = '跳转到引用位置'
      link.onclick = async (event) => {
        event.preventDefault()
        // Resolve on demand so rendering one page never fetches every cited page.
        const target = await pdfDestination(doc, dest).catch(() => null)
        if (!link.isConnected) return
        if (!target) return notify('无法定位此引用')
        followReference(target.block, target.ratio, link)
      }
    } else {
      // PDF.js can infer a protocol or recover URLs from JavaScript actions (newWindow).
      if (!item.url || item.newWindow != null) continue
      const href = referenceUrl(item.unsafeUrl ?? item.url)
      if (!href) continue
      link.href = href
      link.title = '在新标签页打开 ' + href
      link.target = '_blank'
      link.rel = 'noopener noreferrer'
    }
    link.className = 'pdf-link'
    link.setAttribute('aria-label', link.title)
    link.style.left = left * 100 + '%'
    link.style.top = top * 100 + '%'
    link.style.width = (right - left) * 100 + '%'
    link.style.height = (bottom - top) * 100 + '%'
    surface.append(link)
    links.push({ link, left, right, top, bottom })
  }
  if (!links.length) return

  // Keep the text layer as the pointer target, even when a selection starts on a link.
  function linkAt(event) {
    const bounds = surface.getBoundingClientRect()
    const x = (event.clientX - bounds.left) / bounds.width
    const y = (event.clientY - bounds.top) / bounds.height
    return links.find((r) => x >= r.left && x <= r.right && y >= r.top && y <= r.bottom)?.link
  }
  let hovered
  function hover(link) {
    if (link === hovered) return
    hovered?.classList.remove('is-hovered')
    hovered = link
    hovered?.classList.add('is-hovered')
    layer.title = link?.title || ''
  }
  layer.onmousemove = (event) => hover(event.buttons ? null : linkAt(event))
  layer.onmouseleave = () => hover(null)
  layer.onclick = (event) => {
    if (!event.defaultPrevented && getSelection().isCollapsed) linkAt(event)?.click()
  }
}

async function pdfChapters(doc, view) {
  const outline = await doc.getOutline().catch(() => null)
  const chapters = []
  async function collect(nodes, depth) {
    for (const node of nodes || []) {
      try {
        const target = await pdfDestination(doc, node.dest)
        const title = node.title?.trim()
        if (title && target && view.blocks[target.block]) {
          const offset = view.blocks[target.block].text.indexOf(title)
          chapters.push({ ...target, depth, title, start: offset < 0 ? null : offset })
        }
      } catch {
        // A broken destination does not prevent navigation to the other bookmarks.
      }
      await collect(node.items, depth + 1)
    }
  }
  await collect(outline, 0)
  if (chapters.length) return chapters.sort((a, b) => a.block - b.block || a.ratio - b.ratio)
  return view.blocks.flatMap((b, block) => {
    const lines = b.text.split(/\r?\n/)
    let offset = 0
    return lines.flatMap((raw, index) => {
      const start = offset
      offset += raw.length + 1
      const title = raw.trim()
      const match = title.match(/^(\d{1,2}(?:\.\d{1,2})*)\.?\s+(Introduction|Background|Related Work|Methods?|Methodology|Experiments?|Results|Discussion|Conclusions?|Limitations|Appendix|引言|相关工作|方法|实验|结果|讨论|结论)(?:\b|\s|$)/i)
      if (!match || title.length > 100) return []
      return [{ block, ratio: index / lines.length, depth: match[1].split('.').length - 1, title, start }]
    })
  })
}

async function embedPdf(panel, view, url, position, onChapters) {
  const root = '/webjars/pdfjs-dist/6.5.438/'
  const blocks = [...panel.querySelectorAll('.pdf-page')]
  const layouts = new Map(),
    pending = new Map(),
    visible = new Set()
  let job,
    doc,
    observer,
    resize,
    resizeTimer,
    disposed = false,
    zoom = 1,
    fit = false,
    generation = 0
  function go(n) {
    const i = clamp(n, 0, blocks.length - 1)
    if (i === 0) panel.scrollTop = 0
    else
      panel.scrollTop +=
        blocks[i].getBoundingClientRect().top - panel.getBoundingClientRect().top - 8
    $('#pageNo').value = i + 1
  }
  const current = () => getPosition().block
  bind('prevPage', () => go(current() - 1))
  bind('nextPage', () => go(current() + 1))
  $('#pageNo').onchange = (e) => go(Math.floor(Number(e.target.value)) - 1)
  $('#pageNo').onkeydown = (e) => {
    if (e.key === 'Enter') e.target.blur()
  }
  bind('translatePage', () => translate(anchor(current()), 'PARAGRAPH'))
  bind('cropPage', () => visualEditor(current()))
  function release(i) {
    layouts.delete(i)
    const surface = blocks[i].querySelector('.surface')
    surface.replaceChildren()
    delete surface.dataset.ready
  }
  function applyWidth() {
    const width = Math.max(210, panel.clientWidth - (panel.clientWidth < 650 ? 18 : 96))
    const base = Math.min(width, 900)
    if (fit) zoom = width / base
    const scale = zoom
    $('#zoom').textContent = Math.round(scale * 100) + '%'
    $('#fit').classList.toggle('active', fit)
    const pixels = Math.round(base * scale) + 'px'
    if (panel.style.getPropertyValue('--paper-width') === pixels) return false
    panel.style.setProperty('--paper-width', pixels)
    return true
  }
  function rescale(k, fill = false) {
    if (!doc || disposed) return
    const pos = getPosition()
    zoom = clamp(k, 0.5, 3)
    fit = fill
    if (!applyWidth()) return
    generation++
    layouts.clear()
    restorePosition(pos)
    $('#tools').hidden = true
    for (const i of visible) ensure(i)
  }
  bind('zoomIn', () => rescale(zoom + 0.15))
  bind('zoomOut', () => rescale(zoom - 0.15))
  bind('zoom', () => rescale(1))
  bind('fit', () => rescale(1, !fit))
  async function ensure(i) {
    if (!doc || disposed || layouts.has(i)) return
    if (pending.has(i)) return pending.get(i)
    const version = generation
    const task = draw(i, version)
      .catch(() => {
        if (disposed || generation !== version) return
        const target = blocks[i].querySelector('.surface')
        target.innerHTML = `<a target="_blank" rel="noopener" href="${url}#page=${i + 1}">本页渲染失败，打开 PDF 原件 ↗</a>`
      })
      .finally(() => {
        pending.delete(i)
        if (!disposed && version !== generation && visible.has(i)) ensure(i)
      })
    pending.set(i, task)
    return task
  }
  async function draw(i, version) {
    const page = await doc.getPage(i + 1)
    if (disposed || generation !== version || !visible.has(i)) return
    const block = blocks[i],
      surface = block.querySelector('.surface')
    const base = page.getViewport({ scale: 1 })
    block.style.aspectRatio = base.width + '/' + base.height
    const viewport = page.getViewport({ scale: block.clientWidth / base.width })
    const density = Math.min(
      2.5,
      Math.max(1.5, devicePixelRatio),
      Math.sqrt(9000000 / (viewport.width * viewport.height)),
    )
    const canvas = document.createElement('canvas')
    canvas.width = Math.ceil(viewport.width * density)
    canvas.height = Math.ceil(viewport.height * density)
    canvas.setAttribute('aria-hidden', 'true')
    await page.render({ canvas, viewport, transform: [density, 0, 0, density, 0, 0] }).promise
    if (disposed || version !== generation || !visible.has(i)) return
    const layer = document.createElement('div')
    layer.className = 'textLayer'
    layer.dataset.index = i
    layer.id = 'text' + i
    layer.style.setProperty('--total-scale-factor', viewport.scale)
    surface.replaceChildren(canvas, layer)
    let mapping
    try {
      const renderer = new pdfjs.TextLayer({
        textContentSource: await page.getTextContent(),
        container: layer,
        viewport,
      })
      await renderer.render()
      if (generation !== version || disposed || !layer.isConnected) return
      mapping = pdfMapping(layer, view.blocks[i].text)
    } catch {
      layer.replaceChildren()
    }
    if (generation !== version || disposed || !layer.isConnected) return
    layouts.set(i, mapping)
    if (!mapping || !view.blocks[i].text || !layer.textContent.trim()) {
      const hint = document.createElement('small')
      hint.className = 'no-text'
      hint.textContent = '本页文字无法可靠定位，可使用框选图表'
      surface.append(hint)
    }
    surface.dataset.ready = 'true'
    paint()
    page.getAnnotations({ intent: 'display' }).then((items) => {
      if (!disposed && generation === version && layer.isConnected) pdfLinks(doc, items, viewport, layer)
    }).catch(() => {
      // Missing annotations must not replace a successfully rendered page.
    })
  }
  const state = {
    layouts,
    async reveal(i) {
      visible.add(i)
      await ensure(i)
    },
    close() {
      disposed = true
      observer?.disconnect()
      resize?.disconnect()
      clearTimeout(resizeTimer)
      job?.destroy().catch(() => {})
    },
    update() {
      if (document.activeElement !== $('#pageNo')) $('#pageNo').value = current() + 1
    },
  }
  pdfReader = state
  let pdfjs
  try {
    pdfjs = await import(root + 'build/pdf.min.mjs')
    if (disposed) return
    pdfjs.GlobalWorkerOptions.workerSrc = root + 'build/pdf.worker.min.mjs'
    job = pdfjs.getDocument({
      url,
      cMapUrl: root + 'cmaps/',
      cMapPacked: true,
      standardFontDataUrl: root + 'standard_fonts/',
      wasmUrl: root + 'wasm/',
      iccUrl: root + 'iccs/',
      useWasm: false,
      disableWorkerRendering: true,
      isEvalSupported: false,
    })
    doc = await job.promise
    if (doc.numPages !== blocks.length) throw Error('页数不一致')
    const first = await doc.getPage(1)
    if (disposed) return
    const base = first.getViewport({ scale: 1 })
    panel.style.setProperty('--aspect', base.width + '/' + base.height)
    applyWidth()
    restorePosition(position)
    state.update()
    observer = new IntersectionObserver(
      (entries) => {
        for (let e of entries) {
          const i = Number(e.target.dataset.index)
          if (e.isIntersecting) {
            visible.add(i)
            ensure(i)
          } else {
            visible.delete(i)
            release(i)
          }
        }
      },
      { root: panel, rootMargin: '90% 0px' },
    )
    blocks.forEach((b) => observer.observe(b))
    let width = panel.clientWidth
    resize = new ResizeObserver(() => {
      if (panel.clientWidth !== width && !disposed) {
        width = panel.clientWidth
        clearTimeout(resizeTimer)
        if (document.body.classList.contains('resizing-assistant'))
          resizeTimer = setTimeout(() => rescale(zoom, fit), 100)
        else rescale(zoom, fit)
      }
    })
    resize.observe(panel)
    state.ready = true
    pdfChapters(doc, view).then((chapters) => {
      if (!disposed) onChapters(chapters)
    }, () => {
      if (!disposed) onChapters([])
    })
  } catch (error) {
    if (disposed) return
    console.warn('PDF viewer unavailable', error.name)
    onChapters([])
    $('.pdfbar').hidden = true
    panel.innerHTML = `<iframe class="native" title="PDF 原件" src="${url}#page=${(position?.block || 0) + 1}"></iframe>`
    notify('已切换到浏览器查看器，文字标注与位置续接暂不可用')
  }
}
