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
  let r = s.getRangeAt(0)
  selection = null
  if (book.view.fmt === 'PDF') {
    const start = r.startContainer.parentElement?.closest('.textLayer')
    if (!start || !start.contains(r.endContainer)) return notify('请在同一页内选择文字')
    const i = Number(start.dataset.index)
    const pair = pdfReader?.layouts.get(i)?.capture(r)
    if (!pair) return notify('无法准确匹配这段文字，请缩短选区或框选图表')
    selection = anchor(i, pair[0], i, pair[1])
    return toolsAt(r)
  }
  const parent = (n) =>
    (n.nodeType === Node.ELEMENT_NODE ? n : n.parentElement)?.closest('.text[data-index]')
  const a = parent(r.startContainer),
    b = parent(r.endContainer)
  if (!a || !b || a.hidden || b.hidden) return
  selection = anchor(
    +a.dataset.index,
    sourceOffset(a, r.startContainer, r.startOffset, false),
    +b.dataset.index,
    sourceOffset(b, r.endContainer, r.endOffset, true),
  )
  toolsAt(r)
}
function range(a) {
  if (a.fmt !== book.view.fmt || a.hash !== book.view.hash) return
  if (a.fmt === 'PDF') {
    if (
      a.region ||
      a.block !== a.last ||
      book.view.blocks[a.block]?.text.slice(a.start, a.end) !== a.quote
    )
      return
    return pdfReader?.layouts.get(a.block)?.range(a)
  }
  const start = sourcePoint($('#text' + a.block), a.start, false)
  const end = sourcePoint($('#text' + a.last), a.end, true)
  if (!start || !end || anchor(a.block, a.start, a.last, a.end).quote !== a.quote) return
  let r = new Range()
  r.setStart(...start)
  r.setEnd(...end)
  return r
}
// PDF text layers are replaced on zoom. Keep the locator, never a detached Range.
let focusedPassage, focusTimer
function paintFocus() {
  const r = focusedPassage && range(focusedPassage)
  if (r) CSS.highlights?.set('focus', new Highlight(r))
  else CSS.highlights?.delete('focus')
}
function focusPassage(locator) {
  clearTimeout(focusTimer)
  focusedPassage = locator
  paintFocus()
  if (locator) focusTimer = setTimeout(() => focusPassage(null), 3000)
}
function paint() {
  if (!CSS.highlights) return
  const ranges = book.marks.map((x) => range(JSON.parse(x.locator))).filter(Boolean)
  CSS.highlights.set('annotations', new Highlight(...ranges))
  paintFocus()
}
async function jump(a) {
  if (a.fmt !== book.view.fmt) await read(lastItem, a.fmt)
  if (!$('.page') || !book.view.blocks[a.block] || a.hash !== book.view.hash)
    return notify('原文已变化，无法定位')
  if (matchMedia('(max-width:1000px)').matches) {
    closePanel()
    toggleChapters(false)
  }
  if (a.region && a.hash === book.view.hash) {
    $('#block' + a.block).scrollIntoView({ block: 'center' })
    visualEditor(a.block, a.region.index, structuredClone(a))
    return
  }
  if (a.fmt === 'PDF' && a.hash === book.view.hash) {
    $('#block' + a.block)?.scrollIntoView({ block: 'start' })
    await pdfReader?.reveal(a.block)
  }
  let r = range(a)
  if (!r) return notify('无法准确定位到原文，请核对页码和内容')
  if ($('#text' + a.block).hidden) {
    $('#mode').value = 'APPEND'
    translations()
  }
  const cell = r.startContainer.parentElement?.closest('td, th')
  if (cell) cell.scrollIntoView({ block: 'nearest', inline: 'nearest' })
  const panel = $('.page')
  panel.scrollTop +=
    r.getBoundingClientRect().top - panel.getBoundingClientRect().top - panel.clientHeight * 0.32
  focusPassage(a)
  selection = a
  $('#tools').hidden = true
}
function getPosition() {
  let panel = $('.page'),
    top = panel.getBoundingClientRect().top
  const blocks = all('.block')
  // Ignore a sliver of the preceding sheet at the edge of the PDF viewport.
  const edge = top + (book.view.fmt === 'PDF' ? 4 : 0)
  const el = blocks.find((b) => b.getBoundingClientRect().bottom > edge) || blocks.at(-1)
  return {
    fmt: book.view.fmt,
    hash: book.view.hash,
    block: +el.dataset.index,
    ratio: Math.max(0, Math.min(1, (top - el.getBoundingClientRect().top) / el.offsetHeight)),
  }
}
function restorePosition(p) {
  if (!p) return
  const el = $('#block' + p.block),
    panel = $('.page')
  if (!el || p.hash !== book.view.hash) return notify('原文已更新，未自动跳转')
  if (p.block === 0 && p.ratio === 0) {
    panel.scrollTop = 0
    return
  }
  panel.scrollTop +=
    el.getBoundingClientRect().top - panel.getBoundingClientRect().top + el.offsetHeight * p.ratio
}
async function savePosition() {
  if (!user || !book || !$('.page') || !$('.block')) return
  if (book.view.fmt === 'PDF' && !pdfReader?.ready) return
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
  return { todo, done, total, started }
}
function renderFullProgress({ done, total, started } = fullPlan()) {
  const state = book.fullState
  const running = state === 'running'
  const pausing = state === 'pausing'
  const finished = total > 0 && done === total
  const unit = book.view.fmt === 'PDF' ? '页' : '段'
  const status = {
    running: '翻译中',
    pausing: '本' + unit + '完成后暂停',
    paused: '已暂停',
    failed: '翻译中断',
  }
  const meter = $('#fullMeter')
  meter.hidden = !total || !(started || status[state])
  meter.max = total || 1
  meter.value = done
  const progress = $('#progress')
  if (!total) progress.textContent = '无可提取的文字'
  else if (meter.hidden) progress.textContent = ''
  else progress.textContent = (finished ? '完成' : status[state] || '已翻译') + ' ' + done + ' / ' + total
  const [label, symbol] = finished ? ['查看译文', 'translate']
    : pausing ? ['正在暂停…', 'pause']
    : running ? ['暂停翻译', 'pause']
    : started || state === 'failed' ? ['继续全文翻译', 'play'] : ['全文翻译', 'translate']
  for (const button of [$('#fullEntry'), $('#full')]) {
    if (button.title !== label) {
      button.innerHTML = icon(symbol) + '<span>' + label + '</span>'
      button.title = label
      button.setAttribute('aria-label', label)
    }
    button.disabled = pausing || (!total && button.id === 'full')
  }
  $('#readerModel').disabled = running || pausing
}

// Only queue the next block after the current request has been saved by the server.
async function toggleFullTranslation() {
  const data = book
  if (data.fullState === 'pausing') return
  if (data.fullState === 'running') {
    data.fullState = 'pausing'
    renderFullProgress()
    return
  }
  const plan = fullPlan()
  if (!plan.todo.length) {
    $('#translations details')?.scrollIntoView({ block: 'nearest' })
    return
  }
  const panel = $('.page')
  const model = modelId('readerModel') ?? models.configs.find((m) => m.is_default)?.id ?? 0
  data.fullState = 'running'
  renderFullProgress(plan)
  try {
    for (const i of plan.todo) {
      if (book !== data || !panel.isConnected || data.fullState !== 'running') break
      await translate(anchor(i), 'FULL_PAPER', model)
    }
    data.fullState = data.fullState === 'pausing' ? 'paused' : 'idle'
  } catch (error) {
    data.fullState = 'failed'
    if (book === data && panel.isConnected) notify(error.message)
  } finally {
    if (book === data && panel.isConnected) renderFullProgress()
  }
}
function includesLayout(a) {
  return book.view.blocks.slice(a.block, a.last + 1).some(b => b.layout?.length)
}
function translations(previewId = null) {
  renderFullProgress()
  let arr = book.translations.filter((t) => {
    const a = JSON.parse(t.locator)
    return a.fmt === book.view.fmt && a.hash === book.view.hash
  })
  $('#displayOptions').hidden =
    book.view.fmt === 'PDF' ||
    !arr.some((t) => t.status === 'DONE' && t.language === user.profile.language)
  $('#translations').innerHTML = ''
  all('.inline').forEach((el) => el.remove())
  all('.text[data-index]').forEach((el) => (el.hidden = false))
  let latest = new Map(),
    covered = new Set()
  for (let t of arr)
    if (t.id !== previewId && t.status === 'DONE' && t.language === user.profile.language)
      latest.set(t.locator, t)
  for (let t of arr.slice().reverse()) {
    let a = JSON.parse(t.locator),
      inline = val('mode') !== 'SIDE' && book.view.fmt === 'HTML' && latest.get(t.locator) === t
    if (inline) {
      let el = document.createElement('div')
      el.className = 'inline translation'
      el.innerHTML = mathProse(t.result)
      $('#text' + a.block).after(el)
      // A prose translation cannot reconstruct table boundaries or algorithm indentation.
      if (val('mode') === 'REPLACE' && !includesLayout(a)) {
        let span = Array.from({ length: a.last - a.block + 1 }, (_, n) => n + a.block)
        if (span.some((i) => covered.has(i))) el.remove()
        else {
          el.innerHTML =
            sourceHtml(book.view.blocks[a.block], 0, a.start) +
            mathProse(t.result) +
            sourceHtml(book.view.blocks[a.last], a.end)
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
      mathProse(t.result) +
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
  const current = book
  if (scope === 'SELECTION') getSelection().removeAllRanges()
  $('#tools').hidden = true
  $('#translationPreview').hidden = true
  if (scope !== 'FULL_PAPER') notify('正在翻译…')
  let result = await api('read/' + lastItem + '/translate', { anchor: a, scope, model })
  if (current !== book || !$('.page')) return
  book.translations.push(result)
  translations(scope === 'FULL_PAPER' ? null : result.id)
  if (result.status !== 'DONE') throw Error('翻译失败，可在翻译侧栏中重试')
  if (scope !== 'FULL_PAPER') {
    $('#notice').hidden = true
    previewTranslation(result)
  }
}
function previewTranslation(t) {
  const pdf = book.view.fmt === 'PDF'
  const el = $('#translationPreview')
  if (!$('#assistantPanel').hidden && innerWidth <= 1000) closeAssistant()
  el.hidden = false
  el.innerHTML = `<div class="row"><strong class="grow">${icon('translate')} 译文</strong>${glyph('closePreview', 'close', '关闭译文')}</div>
    <div class="prose">${mathProse(t.result)}</div>
    <div class="row">${pdf ? btn('expandPreview', '放大查看', 'secondary') : btn('appendHere', '原文下方', 'secondary') + (includesLayout(JSON.parse(t.locator)) ? '' : btn('replaceHere', '临时替换', 'secondary'))}${btn('sideHere', '在侧栏查看', 'primary', 'panel')}</div>`
  const choose = (mode) => {
    $('#mode').value = mode
    el.hidden = true
    translations()
    if (mode === 'SIDE') openPanel('translations')
  }
  bind('sideHere', () => choose('SIDE'))
  bind('replaceHere', () => choose('REPLACE'))
  bind('appendHere', () => choose('APPEND'))
  bind('closePreview', () => (el.hidden = true))
  bind('expandPreview', () =>
    show('<div class="prose">' + mathProse(t.result) + '</div>', '译文', 'wide'),
  )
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
function readingPosition() {
  if (main.dataset.page === 'last' && book?.view.fmt === 'HTML' && $('.page .block'))
    return getPosition()
}

// Keep at least one working column for the document when panels share a narrow reader.
function makeReaderRoom(opening) {
  if (main.dataset.page !== 'last') return
  const assistant = !$('#assistantPanel').hidden
  const compact = innerWidth <= 1000 || (assistant && innerWidth <= 1350)
  if (opening !== 'assistant' && compact && assistant) closeAssistant()
  if (opening === 'assistant' && compact) {
    closePanel()
    toggleChapters(false)
  } else if (compact || (assistant && innerWidth < 1800) || innerWidth < 1120) {
    if (opening === 'tools') toggleChapters(false)
    else if (opening === 'chapters' || !$('#chapterPane').hidden) closePanel()
  }
}

function openPanel(id) {
  const aside = $('.reader aside')
  const pos = readingPosition()
  makeReaderRoom('tools')
  aside.hidden = false
  syncAssistantWidth()
  if (pos) restorePosition(pos)
  tab(id)
  $('#panelToggle').setAttribute('aria-expanded', 'true')
}
function closePanel() {
  const aside = $('.reader aside')
  const pos = !aside.hidden && readingPosition()
  aside.hidden = true
  syncAssistantWidth()
  if (pos) restorePosition(pos)
  $('#panelToggle').setAttribute('aria-expanded', 'false')
  setActiveTool(null)
}
function setActiveTool(id) {
  for (const button of all('.rail [data-target]')) {
    const active = button.dataset.target === id
    button.classList.toggle('active', active)
    button.setAttribute('aria-pressed', String(active))
  }
}
function tab(id) {
  setActiveTool($('.reader aside').hidden ? null : id)
  all('[data-pane]').forEach((panel) => (panel.hidden = panel.dataset.pane !== id))
  $('#readerPaneTitle').textContent = $('#rail' + id).getAttribute('aria-label')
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
    openPanel('notes')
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
  if ($('.reader aside').hidden) notify(kind === 'HIGHLIGHT' ? '已高亮' : '评论已保存')
}
function renderQuestionPins(groups) {
  for (const container of all('.pins:not(:empty)')) container.replaceChildren()
  for (const [block, questions] of groups) {
    const container = $('#block' + block + ' .pins')
    if (!container) continue
    const first = questions[0]
    const count = questions.length
    const label = (book.view.fmt === 'PDF' ? '本页提问' : '本段提问') + ' · ' + count
    const pin = document.createElement('button')
    pin.className = 'pin'
    pin.id = 'pin' + first.index
    pin.innerHTML = icon('comment') + '<span>' + count + '</span>'
    pin.title = count === 1 ? first.chat.title : label
    pin.setAttribute('aria-label', count === 1 ? '查看提问：' + first.chat.title : label)
    container.append(pin)
    if (count === 1) {
      pin.onclick = first.open
      continue
    }
    const list = document.createElement('div')
    list.className = 'question-list'
    list.popover = 'auto'
    list.setAttribute('aria-label', label)
    list.setAttribute('role', 'group')
    list.innerHTML = '<strong>' + label + '</strong>'
    container.append(list)
    pin.popoverTargetElement = list
    for (const { chat, locator, open } of questions) {
      const row = document.createElement('button')
      row.title = chat.title
      row.innerHTML = `<span>${esc(chat.title)}</span><time></time>
        <small>${esc(locator.region ? '图像区域' : locator.quote.slice(0, 100))}</small>`
      row.onmouseenter = row.onfocus = () => focusPassage(locator.region ? null : locator)
      row.onclick = () => {
        list.hidePopover()
        open()
      }
      list.append(row)
    }
    list.ontoggle = async (event) => {
      if (event.newState !== 'open') return
      const pos = pin.getBoundingClientRect()
      list.dataset.scroll = scrollKey($('.page'))
      const top = pos.bottom + 6 + list.offsetHeight <= innerHeight
        ? pos.bottom + 6 : Math.max(8, pos.top - list.offsetHeight - 6)
      list.style.top = top + 'px'
      list.style.left = clamp(pos.right - list.offsetWidth, 8, innerWidth - list.offsetWidth - 8) + 'px'
      // The reading API only returns titles and anchors. Reuse history for optional dates.
      const chats = assistantChats.length ? assistantChats : await api('chats')
      if (!list.isConnected || !list.matches(':popover-open')) return
      const dates = new Map(chats.map((c) => [c.id, c.activity]))
      list.querySelectorAll('time').forEach((time, i) => {
        time.textContent = chatDate(dates.get(questions[i].chat.id))
      })
    }
  }
}
function scrollKey(panel) {
  return panel.scrollLeft + ',' + panel.scrollTop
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
 ${btn('jump' + i, (a.region ? '图像区域 · ' : '') + a.quote.slice(0, 90), 'quote') + (m.title ? btn('continue' + i, m.title, 'link', 'chat') : `<div class="prose">${mathProse(m.body)}</div>`)}</div>`
      })
      .join('') ||
    '<div class="hint">' + icon('mark') + '<p>选中正文，可高亮、评论或提问。</p></div>'
  const groups = new Map()
  records.forEach((m, i) => {
    let loc = JSON.parse(m.locator)
    bind('jump' + i, () => jump(loc))
    if (m.title) {
      let open = async () => {
        if (!loc.region) await jump(loc)
        await chat(m.id)
      }
      bind('continue' + i, open)
      if (loc.fmt === book.view.fmt && loc.hash === book.view.hash && book.view.blocks[loc.block]) {
        if (!groups.has(loc.block)) groups.set(loc.block, [])
        groups.get(loc.block).push({ index: i, chat: m, locator: loc, open })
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
  renderQuestionPins(groups)
  $('#notes').innerHTML =
    btn('note', '写笔记', 'secondary', 'add') +
    book.notes
      .map(
        (n) =>
          `<details><summary>${esc(n.title)}</summary><div class="prose">${mathProse(n.body)}</div><div class="actions">${btn('edit' + n.id, '编辑', 'subtle', 'edit') + glyph('delete' + n.id, 'bin', '删除笔记')}</div></details>`,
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
  let heading = b.kind.startsWith('h'),
    structured = b.layout?.length,
    object = ['table', 'math', 'figure'].includes(b.kind)
  let imageActions = Array.from({ length: b.images.length }, (_, n) =>
    btn('visual' + i + 'x' + n, '框选图片' + (b.images.length > 1 ? n + 1 : ''), 'subtle', 'mark'),
  ).join('')
  let tools = b.text
    ? btn('para' + i, '翻译', 'subtle', 'translate') +
      btn('explain' + i, object ? '解释对象' : '解释', 'subtle', 'chat')
    : '<small>无法可靠提取文字，请查看原文。</small>'
  let formulas =
    b.kind === 'math'
      ? ''
      : (b.formulas || [])
          .map((f, n) => btn('formula' + i + 'x' + n, '公式 ' + (n + 1), 'subtle'))
          .join('')
  if (formulas && b.formulas.length > 4)
    formulas = `<details class="formula-list"><summary>公式（${b.formulas.length}）</summary><div>${formulas}</div></details>`
  return `<div class="block ${heading ? 'heading' : ''}" id="block${i}" data-index="${i}">
 <div class="pins"></div>
 ${(b.images || []).map((src) => `<img loading="lazy" src="${esc(src)}" alt="论文插图">`).join('')}
 <div class="text ${esc(b.kind)}${structured ? ' structured' : ''}" id="text${i}" data-index="${i}">${structured ? layoutHtml(b) : sourceHtml(b)}</div>
 <div class="block-actions ${object || !b.text ? 'visible' : ''}">${tools + formulas + imageActions}</div></div>`
}
// Keep the live document, selection and scroll position while a second asset arrives.
function watchFormats(id, data) {
  if (!data.paper.paper || data.formats.length !== 1) return
  const bar = $('.readerbar .switch')
  const other = data.view.fmt === 'PDF' ? 'HTML' : 'PDF'
  const button = document.createElement('button')
  button.id = 'pendingFormat'
  const current = () => bar.isConnected && data === book
  function display(text, action) {
    if (!button.isConnected) bar.append(button)
    button.textContent = text
    button.disabled = !action
    button.onclick = action
  }
  async function check() {
    if (!current()) return
    try {
      const state = await api('read/' + id + '/formats')
      if (!current() || !state.ref) return
      if (state.formats.includes(other)) {
        data.formats = state.formats
        bar.innerHTML = data.formats
          .map((f) => btn(f, f, f === data.view.fmt ? 'active' : ''))
          .join('')
        for (const f of data.formats) bind(f, () => read(id, f))
      } else if (state.pending) {
        display(other + ' 下载中…', null)
        setTimeout(check, 1800)
      } else {
        display('重试 ' + other, async () => {
          display(other + ' 下载中…', null)
          try {
            await api('import', { input: state.ref })
          } finally {
            check()
          }
        })
      }
    } catch {
      if (current()) display('刷新格式', check)
    }
  }
  check()
}
function chapterTitleFor(a) {
  if (!a || book?.view.hash !== a.hash || book.view.fmt !== a.fmt) return ''
  const chapters = book.chapters || []
  const chapter = chapters.findLast((c) => c.block < a.block || (c.block === a.block &&
    (c.start == null ? c.ratio === 0 : c.start <= a.start)))
  return (chapter || chapters.find((c) => c.block === a.block))?.title || ''
}

function toggleChapters(open = $('#chapterPane').hidden) {
  const pos = readingPosition()
  if (open) makeReaderRoom('chapters')
  $('#chapterPane').hidden = !open
  syncAssistantWidth()
  if (pos) restorePosition(pos)
  $('#chapterToggle').setAttribute('aria-expanded', String(open))
  if (open) updateChapter()
}

function renderChapters(data, chapters) {
  if (book !== data || !$('#chapterList')) return
  data.chapters = chapters
  const pdf = data.view.fmt === 'PDF'
  $('#chapterList').innerHTML = chapters.map((chapter, index) =>
    `<button type="button" data-chapter="${index}" style="--depth:${Math.min(5, chapter.depth)}">
      <span>${pdf ? esc(chapter.title) : sourceHtml(data.view.blocks[chapter.block])}</span>${pdf ? '<small>' + (chapter.block + 1) + '</small>' : ''}
    </button>`).join('') || '<p>没有可识别的章节。' + (data.view.fmt === 'PDF' ? '可使用页码跳转。' : '') + '</p>'
  all('[data-chapter]').forEach((button) => {
    button.onclick = () => {
      const chapter = chapters[Number(button.dataset.chapter)]
      if (data.view.fmt === 'PDF' && !pdfReader?.ready) return
      restorePosition({ ...chapter, hash: data.view.hash })
      if (matchMedia('(max-width: 1000px)').matches) toggleChapters(false)
      updateChapter()
    }
  })
  updateChapter()
  refreshChatHistory()
}

function updateChapter() {
  if ($('#chapterPane')?.hidden || !$('.page .block') || !book?.chapters?.length) return
  const pos = getPosition()
  const index = book.chapters.findLastIndex((c) => c.block < pos.block ||
    (c.block === pos.block && c.ratio <= pos.ratio + 0.015))
  const current = $('#chapterList [aria-current]')
  const next = $('#chapterList [data-chapter="' + index + '"]')
  if (current === next) return
  current?.removeAttribute('aria-current')
  next?.setAttribute('aria-current', 'location')
}

async function showAcademic(id) {
  show('<div id="public">正在查询 Crossref 与 OpenReview…</div>', '发表与公开评审', 'wide')
  const el = $('#public')
  let a
  try {
    a = await api('academic/' + id)
  } catch (error) {
    if (el.isConnected) el.textContent = '查询失败：' + error.message
    return
  }
  if (!el.isConnected) return
  if (!a.publications) {
    el.textContent = a.status
    return
  }
  let row = (x) =>
    `<div class="entry prose">${mathProse(x.venue || x.body)} <a target="_blank" rel="noreferrer" href="${esc(x.url)}">来源 ↗</a></div>`
  el.innerHTML =
    '<h3>Crossref · 发表信息</h3>' +
    (a.crossrefStatus ? '<p>' + esc(a.crossrefStatus) + '</p>' : '') +
    (a.publications?.map(row).join('') || (a.crossrefStatus ? '' : '未匹配到发表信息')) +
    '<h3>OpenReview · 公开评审及决定</h3>' +
    (a.openReviewStatus ? '<p>' + esc(a.openReviewStatus) + '</p>' : '') +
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
      .join('') || (a.openReviewStatus ? '' : '没有匹配的公开评审'))
}

function htmlChapters(view) {
  // arXiv may use h6 for an abstract immediately below an h1.
  const levels = []
  const chapters = []
  view.blocks.forEach((b, block) => {
    if (!/^h[1-6]$/.test(b.kind)) return
    const level = Number(b.kind[1])
    while (levels.length && levels.at(-1) >= level) levels.pop()
    chapters.push({ block, title: b.text, depth: levels.length, ratio: 0 })
    levels.push(level)
  })
  return chapters
}

let loading = 0
async function read(id, fmt) {
  const request = ++loading
  await savePosition()
  clearTimeout(saveTimer)
  let data = await api('read/' + id + (fmt ? '?fmt=' + encodeURIComponent(fmt) : ''))
  if (request !== loading || !user) return
  if (!$('#assistantPanel').hidden && innerWidth <= 1000) closeAssistant()
  lastItem = id
  book = data
  selection = null
  let view = data.view,
    pdf = view.fmt === 'PDF'
  history.replaceState(null, '', '/?read=' + id + '&fmt=' + view.fmt)
  const panes = [
    ['history', '标注', 'mark'],
    ['translations', '翻译', 'translate'],
    ['notes', '笔记', 'note'],
  ]
  const title = mathTitle(data.paper.title)
  document.title = title.text + ' · PaperReader'
  page(
    `<div class="readerbar"><div class="paper-name">${glyph('backLib', 'back', '返回文献库')}${glyph('chapterToggle', 'list', '章节目录')}<b title="${esc(title.text)}">${title.html}</b></div>
    <div class="switch">${data.formats.map((f) => btn(f, f, f === view.fmt ? 'active' : '')).join('')}</div>
    <div class="reading-actions">${btn('academic', '发表与评审', 'subtle', 'info') + btn('fullEntry', '全文翻译', 'secondary', 'translate') + btn('analyze', '分析本文', 'ai', 'chat') + glyph('panelToggle', 'panel', '展开或收起侧栏')}</div></div>
    <div class="reader"><nav id="chapterPane" aria-label="章节目录" hidden>
      <div class="row between"><b>章节目录</b>${glyph('closeChapters', 'close', '收起章节目录')}</div>
      <div id="chapterList"><p>正在读取章节…</p></div>
    </nav><div class="reading ${pdf ? 'pdf-reader' : 'html-reader'}">
    ${pdf ? pdfBar(view.blocks.length) : '<div class="reading-tools" role="group" aria-label="正文字号"><b aria-hidden="true">Aa</b><span>字号</span>' + glyph('smaller', 'minus', '缩小文字') + '<output id="fontSize"></output>' + glyph('larger', 'add', '放大文字') + '</div>'}
    <article class="page" tabindex="0" aria-label="论文正文"></article></div>
    <aside hidden><div class="reader-pane-head"><b id="readerPaneTitle"></b>${glyph('closePane', 'close', '收起侧栏')}</div>
    <div data-pane="history" id="history"></div>
    <div data-pane="translations"><div class="stack">${modelSelect('readerModel') + btn('full', '全文翻译', 'secondary', 'translate')}
    <div class="translation-status"><progress id="fullMeter" aria-label="全文翻译进度" hidden></progress><small id="progress" role="status"></small></div>
    <label id="displayOptions" hidden>译文显示${selectField('mode', '译文显示',
      [
        ['SIDE', '仅侧栏'],
        ['APPEND', '原文下方'],
        ['REPLACE', '临时替换原文'],
      ],
      'SIDE',
    )}</label>
    </div><div id="translations"></div></div>
    <div data-pane="notes" id="notes"></div></aside>
    <div class="rail">${panes.map(([key, label, image]) => glyph('rail' + key, image, label)).join('')}</div></div>
    <div id="translationPreview" hidden></div>
    <div id="tools" hidden>${btn('highlight', '高亮', '', 'mark') + btn('comment', '评论', '', 'comment') + btn('translate', '翻译', '', 'translate') + btn('ask', '提问', '', 'chat')}</div>`,
    'last',
  )
  bind('backLib', () => library())
  $('#chapterToggle').setAttribute('aria-controls', 'chapterPane')
  $('#chapterToggle').setAttribute('aria-expanded', 'false')
  bind('chapterToggle', () => toggleChapters())
  bind('closeChapters', () => {
    toggleChapters(false)
    $('#chapterToggle').focus()
  })
  for (const [key] of panes) {
    const rail = $('#rail' + key)
    rail.dataset.target = key
    bind('rail' + key, () => (rail.classList.contains('active') ? closePanel() : openPanel(key)))
    rail.setAttribute('aria-controls', key)
  }
  bind('closePane', closePanel)
  bind('panelToggle', () => ($('.reader aside').hidden ? openPanel('history') : closePanel()))
  let panel = $('.page')
  panel.style.fontSize = user.profile.font + 'px'
  panel.innerHTML = `<div class="paper-text">${view.blocks.map(pdf ? pdfPage : blockHTML).join('')}</div>`
  if (!pdf) {
    renderChapters(data, htmlChapters(view))
    $('#fontSize').value = user.profile.font + ' px'
    for (const [id, by] of [
      ['smaller', -1],
      ['larger', 1],
    ])
      bind(id, () => {
        const pos = getPosition()
        panel.style.fontSize = clamp(parseInt(panel.style.fontSize) + by, 12, 36) + 'px'
        $('#fontSize').value = parseInt(panel.style.fontSize) + ' px'
        restorePosition(pos)
      })
  }
  panel.onmouseup = capture
  panel.onkeyup = capture
  panel.ontouchend = () =>
    setTimeout(() => {
      if (panel.isConnected) capture()
    }, 80)
  panel.onmousedown = (e) => {
    if (!e.target.closest('button')) {
      selection = null
      $('#tools').hidden = true
    }
  }
  const pdfUrl = '/api/read/' + id + '/pdf?hash=' + view.hash
  function original(i) {
    let url = pdfUrl + '#page=' + (i + 1)
    show(
      `<iframe title="PDF 原页" class="pdf" src="${url}"></iframe><a target="_blank" href="${url}">新窗口查看原文 ↗</a>`,
      '论文原件',
      'wide',
    )
  }
  bind('pdfView', () => original(pdfReader?.ready ? getPosition().block : 0))
  for (let f of data.formats) bind(f, () => read(id, f))
  watchFormats(id, data)
  if (!pdf)
    view.blocks.forEach((b, i) => {
      bind('para' + i, () => translate(anchor(i), 'PARAGRAPH'))
      bind('explain' + i, () => chat(null, [], 'EXPLAIN', anchor(i)))
      Array.from({ length: b.images.length }, (_, n) =>
        bind('visual' + i + 'x' + n, () => visualEditor(i, n)),
      )
      b.formulas?.forEach((f, n) =>
        bind('formula' + i + 'x' + n, () =>
          chat(null, [], 'EXPLAIN', { ...anchor(i, f.start, i, f.end), kind: 'math' }),
        ),
      )
    })
  bind('highlight', () => addMark('HIGHLIGHT', selection, '高亮'))
  bind('comment', () => markEditor())
  bind('ask', () => {
    if (!selection || selection.block !== selection.last)
      throw Error('问答限同一个段落或同一页内的选区')
    getSelection().removeAllRanges()
    chat(null, [], 'CHAT', selection)
  })
  bind('translate', () => translate(selection, 'SELECTION'))
  bind('analyze', () => chat(null, [id], 'ANALYZE'))
  $('#mode').onchange = () => translations()
  bind('fullEntry', () => {
    if (data.fullState !== 'running') openPanel('translations')
    return toggleFullTranslation()
  })
  bind('full', toggleFullTranslation)
  bind('academic', () => showAcademic(id))
  sidebar()
  translations()
  paint()
  tab('history')
  let p = JSON.parse(data.progress[0]?.locator || 'null')
  closePanel()
  if (pdf) await embedPdf(panel, view, pdfUrl, p, (chapters) => renderChapters(data, chapters))
  else restorePosition(p)
  if (!panel.isConnected) return
  panel.onscroll = () => {
    const questions = panel.querySelector('.question-list:popover-open')
    if (questions?.dataset.scroll && questions.dataset.scroll !== scrollKey(panel)) questions.hidePopover()
    pdfReader?.update()
    updateChapter()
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
 <div class="row between inset">${selectField('pages', '连续页数',
   Array.from({ length: pages }, (_, n) => [n + 1, n ? '连续 ' + (n + 1) + ' 页' : '当前图像']),
   region.pages,
 )}${btn('resetRegion', '选择整图', 'subtle') + btn('explainRegion', '解释所选区域', 'primary', 'chat')}</div>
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
    dialog.close()
    chat(null, [], 'EXPLAIN', { ...anchor(i), region })
  })
  draw()
}
