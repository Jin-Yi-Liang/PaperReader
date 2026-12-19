function anchor(block, start = 0, last = block, end = book.view.blocks[last].text.length) {
  let { fmt, hash, blocks } = book.view
  let quote = blocks
    .slice(block, last + 1)
    .map((b, i) => b.text.slice(i ? 0 : start, i + block === last ? end : undefined))
    .join('\n')
  return { fmt, hash, block, start, last, end, quote, kind: blocks[block].kind }
}
function capture() {
  let s = getSelection()
  if (!s.rangeCount || s.isCollapsed) return
  let r = s.getRangeAt(0),
    a = r.startContainer.parentElement?.closest('.text'),
    b = r.endContainer.parentElement?.closest('.text')
  selection = null
  if (!a || !b || a.hidden || b.hidden) return
  selection = anchor(+a.dataset.index, r.startOffset, +b.dataset.index, r.endOffset)
  toolsAt(r)
}
function range(a) {
  if (a.fmt !== book.view.fmt || a.hash !== book.view.hash) return
  let start = $('#text' + a.block)?.firstChild,
    end = $('#text' + a.last)?.firstChild
  if (
    !start ||
    !end ||
    a.end > end.length ||
    a.start > start.length ||
    anchor(a.block, a.start, a.last, a.end).quote !== a.quote
  )
    return
  let r = new Range()
  r.setStart(start, a.start)
  r.setEnd(end, a.end)
  return r
}
function paint() {
  if (!CSS.highlights) return
  CSS.highlights.clear()
  for (let [name, arr] of [
    ['annotations', book.marks],
    ['questions', book.chats],
  ]) {
    let ranges = arr.map((x) => range(JSON.parse(x.locator))).filter(Boolean)
    CSS.highlights.set(name, new Highlight(...ranges))
  }
}
async function jump(a) {
  if (a.fmt !== book.view.fmt) await read(lastItem, a.fmt)
  if (a.region && a.hash === book.view.hash) {
    $('#block' + a.block).scrollIntoView({ block: 'center' })
    visualEditor(a.block, a.region.index, structuredClone(a))
    return
  }
  let r = range(a)
  if (!r) return notify('原文已变化，无法定位')
  if ($('#text' + a.block).hidden) {
    $('#mode').value = 'APPEND'
    translations()
  }
  $('#block' + a.block).scrollIntoView({ block: 'center' })
  CSS.highlights?.set('focus', new Highlight(r))
  selection = a
  $('#tools').hidden = true
}
function getPosition() {
  let panel = $('.page'),
    top = panel.getBoundingClientRect().top
  let el = all('.block').find((b) => b.getBoundingClientRect().bottom > top) || $('.block')
  return {
    fmt: book.view.fmt,
    hash: book.view.hash,
    block: +el.dataset.index,
    ratio: Math.max(0, Math.min(1, (top - el.getBoundingClientRect().top) / el.offsetHeight)),
  }
}
async function savePosition() {
  if (!user || !book || !$('.page') || !$('.block')) return
  let pos = getPosition()
  try {
    let response = await fetch('/api/read/' + lastItem + '/progress', {
      method: 'POST',
      keepalive: true,
      headers: { 'Content-Type': 'application/json', 'X-Reader': '1' },
      body: JSON.stringify(pos),
    })
    if (!response.ok) throw Error()
  } catch {
    notify('阅读位置保存失败，继续滚动时将重试')
  }
}
window.addEventListener('pagehide', savePosition)
async function refreshBook() {
  await savePosition()
  await read(lastItem, book.view.fmt)
}
function fullPlan() {
  const { blocks, fmt, hash } = book.view
  const indices = blocks.flatMap((b, i) => (b.text.trim() ? [i] : []))
  const complete = new Set()
  let started = false
  for (const t of book.translations) {
    if (t.scope !== 'FULL_PAPER' || t.language !== user.profile.language) continue
    const a = JSON.parse(t.locator)
    if (a.hash !== hash || a.fmt !== fmt || a.quote !== blocks[a.block]?.text) continue
    started = true
    if (t.status === 'DONE') complete.add(a.block)
  }
  const todo = indices.filter((i) => !complete.has(i))
  const total = indices.length
  const done = total - todo.length
  const running = $('#full').disabled
  $('#progress').textContent = !total
    ? '无可提取的文字'
    : !todo.length
      ? '完成 ' + done + ' / ' + total
      : started || running
        ? (running ? '全文翻译 ' : '已翻译 ') + done + ' / ' + total
        : ''
  $('#full span').textContent = started && todo.length && !running ? '继续全文翻译' : '全文翻译'
  return todo
}
function translations() {
  fullPlan()
  let arr = book.translations.filter((t) => JSON.parse(t.locator).hash === book.view.hash)
  $('#translations').innerHTML = ''
  all('.inline').forEach((el) => el.remove())
  all('.text').forEach((el) => (el.hidden = false))
  let latest = new Map(),
    covered = new Set()
  for (let t of arr)
    if (t.status === 'DONE' && t.language === user.profile.language) latest.set(t.locator, t)
  for (let t of arr.slice().reverse()) {
    let a = JSON.parse(t.locator),
      inline = book.view.fmt === 'HTML' && latest.get(t.locator) === t
    if (inline) {
      let el = document.createElement('div')
      el.className = 'inline translation'
      el.textContent = t.result
      $('#text' + a.block).after(el)
      if (val('mode') === 'REPLACE') {
        let span = Array.from({ length: a.last - a.block + 1 }, (_, n) => n + a.block)
        if (span.some((i) => covered.has(i))) el.remove()
        else {
          el.textContent =
            book.view.blocks[a.block].text.slice(0, a.start) +
            t.result +
            book.view.blocks[a.last].text.slice(a.end)
          for (let i of span) {
            covered.add(i)
            $('#text' + i).hidden = true
          }
        }
      }
    }
    let el = document.createElement('details')
    el.open = !inline && t === arr.at(-1)
    el.innerHTML =
      '<summary>' +
      esc((t.status === 'DONE' ? '译文' : '待重试') + ' · ' + a.quote.slice(0, 28)) +
      '</summary><div class="translation">' +
      esc(t.result) +
      '</div>' +
      btn('retryT' + t.id, '重新翻译') +
      btn('back' + t.id, '原文')
    $('#translations').append(el)
    bind('retryT' + t.id, () => translate(a, t.scope))
    bind('back' + t.id, () => jump(a))
  }
}
async function translate(a, scope, model = modelId('readerModel')) {
  if (!a?.quote.trim()) throw Error('请先选择可提取的原文')
  let current = book
  tab('translations')
  let result = await api('read/' + lastItem + '/translate', { anchor: a, scope, model })
  if (current !== book || !$('.page')) return
  book.translations.push(result)
  translations()
  tab('translations')
  if (result.status !== 'DONE') throw Error('翻译失败，可在译文记录中重试')
}
function toolsAt(r) {
  let tools = $('#tools')
  tools.hidden = false
  let bounds = r.getBoundingClientRect()
  tools.style.left =
    Math.max(
      8,
      Math.min(
        innerWidth - tools.offsetWidth - 8,
        bounds.left + bounds.width / 2 - tools.offsetWidth / 2,
      ),
    ) + 'px'
  tools.style.top =
    (bounds.top > 70
      ? bounds.top - tools.offsetHeight - 8
      : Math.min(innerHeight - tools.offsetHeight - 8, bounds.bottom + 8)) + 'px'
}
function tab(id) {
  all('[data-pane]').forEach((panel) => (panel.hidden = panel.dataset.pane !== id))
  all('.tabs button').forEach((b) => b.classList.toggle('active', b.id === id + 'Tab'))
}
function noteEditor(n = {}) {
  let id = lastItem
  show(
    field('nt', '笔记标题') +
      '<textarea id="nb" rows="12" placeholder="记录想法、公式或代码"></textarea><div class="actions">' +
      btn('saveNote', '保存笔记', 'primary') +
      '</div>',
    n.id ? '编辑笔记' : '新建笔记',
  )
  $('#nt').value = n.title || ''
  $('#nb').value = n.body || ''
  bind('saveNote', async () => {
    await api('read/' + id + '/note', { note: n.id, title: val('nt'), body: val('nb') })
    await refreshBook()
    tab('notes')
  })
}
function markEditor(m = null, parent = null) {
  let a = parent ? JSON.parse(parent.locator) : selection
  show(
    `<textarea id="remark" placeholder="写下你的想法">${esc(m?.body)}</textarea><div class="actions">${btn('saveRemark', '保存', 'primary')}</div>`,
    m ? '编辑标注' : '添加评论',
  )
  $('#remark').focus()
  bind('saveRemark', async () => {
    if (m) {
      let body = val('remark')
      await api('read/' + lastItem + '/mark/' + m.id, { body }, 'PUT')
      m.body = body
    } else await addMark('COMMENT', a, val('remark'), parent?.id)
    dialog.close()
    sidebar()
    tab('history')
  })
}
async function addMark(kind, a, body, highlight) {
  let mark = { anchor: a, kind, body, highlight },
    id = await api('read/' + lastItem + '/mark', mark)
  book.marks.push({ ...mark, id, locator: JSON.stringify(a) })
  sidebar()
  paint()
  tab('history')
}
function sidebar() {
  let base = 'read/' + lastItem + '/',
    records = [...book.marks, ...book.chats]
  $('#history').innerHTML =
    records
      .map((m, i) => {
        let a = JSON.parse(m.locator),
          type = m.title
            ? a.region
              ? '图像区域'
              : { math: '公式', table: '表格', figure: '图注' }[a.kind] || '问答'
            : m.kind === 'HIGHLIGHT'
              ? '高亮'
              : '评论'
        return `<div class="entry"><div class="row"><small class="grow">${type} · ${a.fmt} ${a.fmt === 'PDF' ? '第 ' + (a.block + 1) + ' 页' : ''}</small>
 ${m.title ? '' : (m.kind === 'HIGHLIGHT' ? glyph('reply' + i, 'comment', '评论高亮') : '') + glyph('editMark' + i, 'edit', '编辑标注') + glyph('unmark' + i, 'bin', '删除标注')}</div>
 ${btn('jump' + i, (a.region ? '图像区域 · ' : '') + a.quote.slice(0, 90), 'quote') + (m.title ? btn('continue' + i, m.title, 'link', 'chat') : `<div class="prose">${esc(m.body)}</div>`)}</div>`
      })
      .join('') ||
    '<div class="hint">' + icon('mark') + '<p>选中正文，可高亮、评论或提问。</p></div>'
  all('.pin').forEach((e) => e.remove())
  records.forEach((m, i) => {
    let loc = JSON.parse(m.locator)
    bind('jump' + i, () => jump(loc))
    if (m.title) {
      let open = async () => {
        if (!loc.region && (loc.fmt !== book.view.fmt || range(loc))) await jump(loc)
        await chat(m.id)
      }
      bind('continue' + i, open)
      if (range(loc) || (loc.region && loc.hash === book.view.hash)) {
        $('#block' + loc.block + ' .pins').insertAdjacentHTML(
          'beforeend',
          glyph('pin' + i, 'comment', m.title),
        )
        $('#pin' + i).classList.add('pin')
        bind('pin' + i, open)
      }
    }
    bind('reply' + i, () => markEditor(null, m))
    bind('editMark' + i, () => markEditor(m))
    bind('unmark' + i, async () => {
      if (!confirm('删除这条标注？')) return
      await del(base + 'annotation/' + m.id)
      book.marks = book.marks.filter((x) => x.id !== m.id)
      sidebar()
      paint()
    })
  })
  $('#notes').innerHTML =
    btn('note', '写笔记', 'secondary', 'add') +
    book.notes
      .map(
        (n) =>
          `<details><summary>${esc(n.title)}</summary><div class="prose">${esc(n.body)}</div><div class="actions">${btn('edit' + n.id, '编辑', 'subtle', 'edit') + glyph('delete' + n.id, 'bin', '删除笔记')}</div></details>`,
      )
      .join('')
  bind('note', () => noteEditor())
  for (let n of book.notes) {
    bind('edit' + n.id, () => noteEditor(n))
    bind('delete' + n.id, async () => {
      if (confirm('永久删除这份笔记？')) {
        await del(base + 'note/' + n.id)
        book.notes = book.notes.filter((x) => x.id !== n.id)
        sidebar()
      }
    })
  }
}
function blockHTML(b, i) {
  let pdf = b.kind === 'page',
    heading = b.kind.startsWith('h'),
    object = ['table', 'math', 'figure'].includes(b.kind)
  let imageActions = Array.from({ length: pdf ? 1 : b.images.length }, (_, n) =>
    btn(
      'visual' + i + 'x' + n,
      pdf ? '框选图表' : '框选图片' + (b.images.length > 1 ? n + 1 : ''),
      'subtle',
      'mark',
    ),
  ).join('')
  let tools = b.text
    ? btn('para' + i, pdf ? '翻译本页' : '翻译', 'subtle', 'translate') +
      btn('explain' + i, object ? '解释对象' : '解释', 'subtle', 'chat')
    : '<small>无法可靠提取文字，请查看原文。</small>'
  let formulas =
    b.kind === 'math'
      ? ''
      : (b.formulas || [])
          .map((f, n) => btn('formula' + i + 'x' + n, '公式 ' + (n + 1), 'subtle'))
          .join('')
  return `<div class="block ${heading ? 'heading' : ''}" id="block${i}" data-index="${i}">
 <div class="pins"></div>
 ${pdf ? btn('pdf' + i, '查看 PDF 第 ' + (i + 1) + ' 页', 'link', 'file') : ''}
 ${(b.images || []).map((src) => `<img loading="lazy" src="${esc(src)}" alt="论文插图">`).join('')}
 <div class="text ${b.kind === 'page' ? 'sheet' : esc(b.kind)}" id="text${i}" data-index="${i}">${esc(b.text)}</div>
 <div class="block-actions ${object || !b.text ? 'visible' : ''}">${tools + formulas + imageActions}</div></div>`
}
let loading = 0
async function read(id, fmt) {
  let request = ++loading
  await savePosition()
  clearTimeout(saveTimer)
  let data = await api('read/' + id + (fmt ? '?fmt=' + encodeURIComponent(fmt) : ''))
  if (request !== loading || !user) return
  lastItem = id
  book = data
  selection = null
  let view = data.view,
    pdf = view.fmt === 'PDF'
  history.replaceState(null, '', '/?read=' + id + '&fmt=' + view.fmt)
  page(
    `<div class="readerbar">${glyph('backLib', 'back', '返回文献库')}<b title="${esc(data.paper.title)}">${esc(data.paper.title)}</b>
 <div class="switch">${data.formats.map((f) => btn(f, f, f === view.fmt ? 'active' : '')).join('')}</div>
 ${btn('academic', '发表与评审', 'subtle') + btn('analyze', '分析本文', 'primary', 'chat')}</div>
 <div class="reader"><div class="reading">
 <div class="reading-tools"><select id="toc" aria-label="章节与位置"><option value="">章节与位置</option>${options(view.blocks.flatMap((b, i) => (pdf || b.kind.startsWith('h') ? [[i, pdf ? '第 ' + (i + 1) + ' 页' : b.text]] : [])))}</select>
 ${pdf ? btn('pdfView', '原版 PDF', 'subtle', 'file') : ''}</div><article class="page"></article></div>
 <aside><div class="tabs">${btn('historyTab', '标注') + btn('translationsTab', '翻译') + btn('notesTab', '笔记')}</div>
 <div data-pane="history" id="history"></div>
 <div data-pane="translations"><div class="stack">${modelSelect('readerModel')}<select id="mode" aria-label="译文显示" ${pdf ? 'hidden' : ''}>${options(
   [
     ['APPEND', '附加译文'],
     ['REPLACE', '临时替换原文'],
   ],
   user.profile.mode,
 )}</select>${btn('full', '全文翻译', 'secondary', 'translate')}<small id="progress"></small></div><div id="translations"></div></div>
 <div data-pane="notes" id="notes"></div></aside></div>
 <div id="tools" hidden>${btn('highlight', '高亮', '', 'mark') + btn('comment', '评论', '', 'comment') + btn('translate', '翻译', '', 'translate') + btn('ask', '提问', '', 'chat')}</div>`,
    'last',
  )
  bind('backLib', () => library())
  for (let k of ['history', 'translations', 'notes']) bind(k + 'Tab', () => tab(k))
  let panel = $('.page')
  panel.style.fontSize = user.profile.font + 'px'
  panel.innerHTML = `<div class="paper-text">${pdf ? '<small>逐页提取文本 · 排版以 PDF 原件为准。扫描件或乱码无法可靠定位。</small>' : ''}${view.blocks.map(blockHTML).join('')}</div>`
  $('#toc').onchange = (e) => {
    if (e.target.value) $('#block' + e.target.value)?.scrollIntoView()
  }
  panel.onmouseup = capture
  panel.onkeyup = capture
  panel.ontouchend = () => setTimeout(capture, 80)
  panel.onmousedown = (e) => {
    if (!e.target.closest('button')) {
      selection = null
      $('#tools').hidden = true
    }
  }
  function original(i) {
    let url = '/api/read/' + id + '/pdf#page=' + (i + 1)
    show(
      `<iframe title="PDF 原页" class="pdf" src="${url}"></iframe><a target="_blank" href="${url}">新窗口查看原文 ↗</a>`,
      '论文原件',
      'wide',
    )
  }
  bind('pdfView', () => original(getPosition().block))
  for (let f of data.formats) bind(f, () => read(id, f))
  view.blocks.forEach((b, i) => {
    bind('para' + i, () => translate(anchor(i), 'PARAGRAPH'))
    bind('explain' + i, () => chat(null, [], 'EXPLAIN', anchor(i)))
    Array.from({ length: pdf ? 1 : b.images.length }, (_, n) =>
      bind('visual' + i + 'x' + n, () => visualEditor(i, n)),
    )
    b.formulas?.forEach((f, n) =>
      bind('formula' + i + 'x' + n, () => chat(null, [], 'EXPLAIN', anchor(i, f.start, i, f.end))),
    )
    bind('pdf' + i, () => original(i))
  })
  bind('highlight', () => addMark('HIGHLIGHT', selection, '高亮'))
  bind('comment', () => markEditor())
  bind('ask', () => {
    if (!selection || selection.block !== selection.last)
      throw Error('问答限同一个段落或同一页内的选区')
    chat(null, [], 'CHAT', selection)
  })
  bind('translate', () => translate(selection, 'SELECTION'))
  bind('analyze', () => chat(null, [id], 'ANALYZE'))
  $('#mode').onchange = translations
  bind('full', async () => {
    let button = $('#full'),
      model = modelId('readerModel') ?? models.configs.find((m) => m.is_default)?.id ?? 0
    button.disabled = true
    try {
      for (const i of fullPlan()) {
        if (book !== data || !panel.isConnected) return
        await translate(anchor(i), 'FULL_PAPER', model)
      }
    } finally {
      button.disabled = false
      if (panel.isConnected) fullPlan()
    }
  })
  bind('academic', async () => {
    show('<div id="public">正在查询 Crossref 与 OpenReview…</div>', '发表与公开评审', 'wide')
    let el = $('#public'),
      a = await api('academic/' + id)
    let row = (x) =>
      `<div class="entry prose">${esc(x.venue || x.body)} <a target="_blank" rel="noreferrer" href="${esc(x.url)}">来源 ↗</a></div>`
    el.innerHTML =
      esc(a.status) +
      '<h3>发表信息 · 按题名匹配</h3>' +
      (a.publications?.map(row).join('') || '暂无可用记录') +
      '<h3>OpenReview · 公开评审及决定</h3>' +
      (a.forums?.map(row).join('') || '') +
      (a.reviews
        ?.map(
          (x) =>
            row(x) +
            a.responses
              .filter((y) => y.review === x.id)
              .map((y) => '<b>作者回复</b>' + row(y))
              .join(''),
        )
        .join('') || '暂无可用记录')
  })
  sidebar()
  translations()
  paint()
  tab('history')
  let p = JSON.parse(data.progress[0]?.locator || 'null')
  if (p) {
    let el = $('#block' + p.block)
    if (el && p.hash === view.hash)
      panel.scrollTop +=
        el.getBoundingClientRect().top -
        panel.getBoundingClientRect().top +
        el.offsetHeight * p.ratio
    else notify('原文已更新，未自动跳转')
  }
  panel.onscroll = () => {
    clearTimeout(saveTimer)
    saveTimer = setTimeout(savePosition, 350)
    $('#tools').hidden = true
  }
}
function visualEditor(i, index = 0, saved = null) {
  const { fmt, hash, blocks } = book.view
  const src = `/api/read/${lastItem}/image?fmt=${fmt}&hash=${hash}&block=${i}&index=${index}`
  const pages = fmt === 'PDF' ? Math.min(3, blocks.length - i) : 1
  const region = saved?.region || { x: 0, y: 0, width: 1, height: 1, index, pages: 1 }
  show(
    `<p>拖动框选图表、公式或局部区域。${pages > 1 ? '跨页时会每页截取同一区域。' : ''}</p>
 <div class="row between inset"><select id="pages" aria-label="连续页数">${options(
   Array.from({ length: pages }, (_, n) => [n + 1, n ? '连续 ' + (n + 1) + ' 页' : '当前图像']),
   region.pages,
 )}</select>${btn('resetRegion', '选择整图', 'subtle') + btn('explainRegion', '解释所选区域', 'primary', 'chat')}</div>
 <small>${fmt === 'PDF' ? '仅发送框选图像和页码，不附加整页文字。' : '视觉模型将收到选定区域、当前对象文本及相关上下文。'}</small>
 <div id="visual"><img draggable="false" alt="无法读取图片，请检查源文件或切换阅读格式" src="${src}"><div></div></div>`,
    '图像与区域',
    'wide',
  )
  let area = $('#visual'),
    frame = $('#visual div'),
    start
  $('#explainRegion').disabled = true
  $('#visual img').onload = () => ($('#explainRegion').disabled = false)
  function draw() {
    Object.assign(frame.style, {
      left: region.x * 100 + '%',
      top: region.y * 100 + '%',
      width: region.width * 100 + '%',
      height: region.height * 100 + '%',
    })
  }
  function point(e) {
    let r = area.getBoundingClientRect()
    return [
      clamp((e.clientX - r.left) / r.width, 0, 1),
      clamp((e.clientY - r.top) / r.height, 0, 1),
    ]
  }
  area.onpointerdown = (e) => {
    start = point(e)
    area.setPointerCapture(e.pointerId)
  }
  area.onpointermove = (e) => {
    if (!start) return
    let [x, y] = point(e)
    Object.assign(region, {
      x: Math.min(x, start[0]),
      y: Math.min(y, start[1]),
      width: Math.abs(x - start[0]),
      height: Math.abs(y - start[1]),
    })
    draw()
  }
  area.onlostpointercapture = () => (start = null)
  bind('resetRegion', () => {
    Object.assign(region, { x: 0, y: 0, width: 1, height: 1 })
    draw()
  })
  bind('explainRegion', () => {
    if (region.width < 0.01 || region.height < 0.01) throw Error('请选择更大的区域')
    region.pages = +val('pages')
    chat(null, [], 'EXPLAIN', { ...anchor(i), region })
  })
  draw()
}
