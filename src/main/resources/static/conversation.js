const statusLabels = {
  RUNNING: '执行中',
  FAILED: '失败',
  CANCELLED: '已取消',
  DONE: '已完成',
  NEW: '等待执行',
}
const errors = {
  TIMEOUT: '请求超时',
  MODEL_UNAVAILABLE: '模型不可用',
  RESOURCE_UNAVAILABLE: '材料或授权发生变化',
  SEARCH_UNAVAILABLE: 'arXiv 查询不可用',
  NO_RESULTS: '没有匹配结果',
  INTERRUPTED: '运行中断',
  STORAGE_FAILURE: '文件保存失败',
}
function taskDetails(d) {
  if (!user.admin || !d.tasks) return ''
  return (
    `<details class="runs" ${['FAILED', 'RUNNING'].includes(d.tasks.at(-1)?.status) ? 'open' : ''}><summary>任务与运行记录</summary>` +
    d.tasks
      .map(
        (t) => `<div class="entry">
 <div class="row"><b>${esc(t.model_name)}</b><small>${statusLabels[t.status]} ${t.revoked ? '· 授权失效' : errors[t.error_code] || ''}</small>
</div>
 ${d.runs
   .filter((r) => r.task === t.id)
   .map(
     (
       r,
     ) => `<div class="run"><small>第 ${r.attempt} 次 · ${statusLabels[r.status]} ${esc(r.usage_json)}</small>
 <div class="row">${d.files
   .filter((f) => f.run_id === r.id)
   .map(
     (f) =>
       `<a download="${esc(f.kind)}" href="/api/files/${r.id}/${esc(f.kind)}">${esc(f.kind)}</a>`,
   )
   .join('')}</div></div>`,
   )
   .join('')}</div>`,
      )
      .join('') +
    '</details>'
  )
}
function replyActions(m) {
  const state = m.reply_status
  if (!state || state === 'RUNNING') return ''
  const actions = []
  if (state !== 'DONE') actions.push(`<small>${statusLabels[state]}</small>`)
  if (m.revoked) actions.push('<small>授权已失效</small>')
  else {
    if (['FAILED', 'CANCELLED'].includes(state))
      actions.push(btn('retry' + m.id, '重试', 'secondary'))
    if (m.hasMaterials) actions.push(btn('revoke' + m.id, '撤销授权', 'subtle'))
  }
  return actions.length ? `<div class="row reply-actions">${actions.join('')}</div>` : ''
}
// Parse only assistant replies. Persisted messages and source anchors stay untouched.
function createAnswerRenderer() {
  const md = window.markdownit({ html: false, breaks: true })
  md.validateLink = (url) => /^https?:\/\//i.test(url)
  md.renderer.rules.link_open = (tokens, i, options, env, renderer) => {
    tokens[i].attrSet('target', '_blank')
    tokens[i].attrSet('rel', 'noopener noreferrer')
    return renderer.renderToken(tokens, i, options)
  }
  // Never fetch an image chosen by a model when the conversation opens.
  md.renderer.rules.image = (tokens, i) => esc(tokens[i].content)

  // Consume TeX before Markdown escapes and emphasis, outside code spans and fences.
  const atCursor = new RegExp(mathTokens.source, 'y')
  md.inline.ruler.before('escape', 'formula', (state, silent) => {
    if (state.src[state.pos] !== '$' && state.src[state.pos] !== '\\') return false
    atCursor.lastIndex = state.pos
    const match = atCursor.exec(state.src)
    if (!match || atCursor.lastIndex > state.posMax) return false
    if (!silent) state.push('formula', '', 0).meta = match
    state.pos = atCursor.lastIndex
    return true
  })
  md.renderer.rules.formula = (tokens, i) => renderFormula(tokens[i].meta)
  return md
}

let answerRenderer
function answerHtml(body) {
  if (!window.markdownit) return mathProse(body)
  answerRenderer ??= createAnswerRenderer()
  return answerRenderer.render(body ?? '')
}

function splitApproach(body) {
  const match = /^(?:Approach|思路|分析思路)[：:][ \t]*([^\n]+)(?:\n+|$)/i.exec(body)
  return match ? [match[1], body.slice(match[0].length)] : ['', body]
}

function completedAnswer(body) {
  const [approach, answer] = splitApproach(body)
  const panel =
    approach && answer
      ? `<details class="approach"><summary>分析思路</summary><div>${answerHtml(approach)}</div></details>`
      : ''
  return panel + answerHtml(panel ? answer : body)
}

function renderMessage(m, d) {
  let ai = m.role_name === 'assistant'
  return `<div class="${ai ? 'answer' : 'question'}"><small>${ai ? 'AI 回答' : '我的提问'}</small><div class="prose">${ai ? completedAnswer(m.body) : mathProse(m.body)}</div>
 ${d.refs
   .filter((r) => r.message === m.id)
   .map((r) =>
     r.item
       ? btn('ref' + r.id, '[' + r.item + '] ' + r.title, 'source', 'file')
       : '<small>原文已失效 · ' + esc(r.title) + '</small>',
   )
   .join('')}
 ${replyActions({ ...m, hasMaterials: d.refs.some((r) => r.message === m.id) })}
 ${d.external
   .filter((r) => r.message === m.id)
   .map(
     (r) =>
       `<div class="row entry"><a rel="noreferrer" target="_blank" href="${esc(r.url)}">${esc(r.title)} ↗</a><button class="external secondary" data-url="${esc(r.url)}">加入文献库</button></div>`,
   )
   .join('')}</div>`
}
function suggestedQuestion(goal, locator, count, followup) {
  if (goal === 'DISCOVER') return ''
  if (goal === 'ANALYZE')
    return count > 1
      ? '请比较所选论文的研究问题、方法、实验结果与局限，并逐篇注明依据。'
      : '请概括论文的研究问题、方法、主要结论与局限，并注明原文依据。'
  if (goal === 'RECOMMEND')
    return '请从所选文献中推荐下一篇值得阅读的论文，说明推荐理由并注明来源。'
  if (goal === 'EXPLAIN') {
    if (locator?.region) return '请解释框选区域的内容及其含义，指出无法辨认的部分。'
    return (
      {
        math: '请逐项说明这个公式中的符号、运算关系和它在文中的作用。',
        table: '请解释表格中的指标、主要差异和能从数据中得出的结论。',
        figure: '请依据图注和邻文说明这张图的含义，注明无法确定的信息。',
      }[locator?.kind] || '请结合上下文解释这段原文的关键概念和论证过程。'
    )
  }
  if (followup) return '请进一步解释上一个回答中的关键依据。'
  if (locator) return '请解释选中内容的含义，指出关键概念。'
  return count
    ? '请依据本轮授权的文献回答，并注明来源。'
    : '请帮我梳理这个研究问题的关键概念和可能的研究方向。'
}
function quoteHtml(a) {
  const view = book?.view
  if (a.fmt === 'HTML' && a.hash === view?.hash && a.block === a.last) {
    const block = view.blocks[a.block]
    if (block?.text.slice(a.start, a.end) === a.quote) return sourceHtml(block, a.start, a.end)
  }
  return a.kind === 'math' ? (typeset(a.quote) ?? esc(a.quote)) : esc(a.quote)
}
function materialChoices(items) {
  return lib.items.filter((i) => i.active !== false).map((i) =>
    `<label><input type="checkbox" class="scope" value="${i.id}" ${items.has(i.id) ? 'checked' : ''}>${esc(i.title)}</label>`
  ).join('')
}

// The drawer can stay mounted while the library changes or a document is imported.
function syncMaterials() {
  const choices = $('#materialChoices')
  if (!choices || !lib) return
  const checked = new Set(all('.scope:checked').map((e) => Number(e.value)))
  choices.innerHTML = materialChoices(checked)
  $('#scope').onchange?.()
}

function compose(bound, items, goal) {
  let goals = bound
    ? [
        ['CHAT', '选区问答'],
        ['EXPLAIN', '结合邻文解释'],
      ]
    : [
        ['CHAT', '全局问答'],
        ['ANALYZE', '论文分析'],
        ['RECOMMEND', '库内推荐'],
        ['DISCOVER', '检索 arXiv'],
      ]
  return `<div class="composer">${
    bound
      ? ''
      : `<details id="scope"><summary>授权材料 · <span id="scopeCount"></span></summary>
 <label><input type="checkbox" id="whole">本轮授权整个个人库</label>
 <div id="materialChoices">${materialChoices(new Set(items))}</div></details>`
  }
 <small id="publicQuery" hidden>问题将作为公开检索词发送至 arXiv。请勿填写私人内容。</small>
 <textarea id="question" aria-label="问题或研究目标" placeholder="输入问题或研究目标…"></textarea>
 <small id="scopePrompt" role="status" hidden>先选择至少一篇参考文献。</small>
 <div class="row">${modelSelect() + selectField('goal', '任务类型', goals, goal) + btn('send', '发送', 'primary', 'send')}</div></div>`
}
let activeStream
function stopWatching() {
  clearTimeout(poll)
  activeStream?.close()
  activeStream = null
}

function progressHtml() {
  return `<div class="live-reply">
    <details open class="thinking"><summary>${icon('chat')}<span role="status" id="liveStage">正在准备回答</span><time id="elapsed"></time></summary>
    <div id="liveSteps">正在核对本轮材料和对话范围</div><div id="publicSummary"></div></details>
    <div id="liveText" class="prose"></div></div>`
}

function watchReply(id, message, current, reload, scroll) {
  const source = new EventSource(`/api/chats/${id}/messages/${message}/stream`)
  activeStream = source
  let text = '', frame = 0
  const listening = () => current() && activeStream === source
  source.addEventListener('progress', (event) => {
    if (!listening()) return
    const update = JSON.parse(event.data)
    const follow = scroll.scrollHeight - scroll.scrollTop - scroll.clientHeight < 100
    $('#liveStage').textContent = update.stage
    $('#elapsed').textContent = update.elapsed + ' 秒'
    const steps = []
    if (update.sources) steps.push('已读取 ' + update.sources + ' 份材料')
    if (update.turns) steps.push('已参考 ' + update.turns + ' 轮对话')
    if (update.thinking) steps.push('思考进度 · ' + update.thinking + ' 个字符')
    $('#liveSteps').textContent = steps.join(' · ') || '正在处理本轮问题'
    text += update.delta
    const [approach, answer] = splitApproach(text)
    $('#publicSummary').textContent = approach || update.summary
    if (update.delta) {
      cancelAnimationFrame(frame)
      frame = requestAnimationFrame(() => {
        if (!listening()) return
        $('#liveText').innerHTML = answerHtml(answer)
        if (follow) scroll.scrollTop = scroll.scrollHeight
      })
    }
  })
  function settle(delay) {
    if (!listening()) return
    stopWatching()
    poll = setTimeout(() => {
      if (current()) reload(id)
    }, delay)
  }
  source.addEventListener('settled', () => settle(0))
  source.onerror = () => settle(1000)
}

function chatTitle(c) {
  const first = (c.first_question || c.title || '新对话').replace(/\s+/g, ' ').trim()
  if (!c.renamed_title && c.locator && first.startsWith('请解释选中内容的含义')) {
    const excerpt = JSON.parse(c.locator).quote?.replace(/\s+/g, ' ').trim()
    if (excerpt) return excerpt
  }
  return c.renamed_title || first.match(/^.+?(?:[。！？!?]|\.(?=\s))/)?.[0] || first
}

let chatRequest = 0
let assistantChats = []
let assistantSelection
let assistantId
const assistantSizeKey = 'paperreader.assistantWidth'
let preferredWidth = Number(localStorage.getItem(assistantSizeKey))

function syncAssistantWidth() {
  if ($('#assistantPanel').hidden || innerWidth <= 1000) return
  const viewport = document.documentElement.clientWidth
  const reader = main.dataset.page === 'last'
  const reserved = reader
    ? 480 + $('.rail').offsetWidth + $('#chapterPane').offsetWidth + $('.reader aside').offsetWidth
    : 320 + main.offsetLeft + 2 * parseFloat(getComputedStyle(main).paddingLeft) + 24
  const max = Math.max(320, Math.floor(Math.min(viewport * .6, viewport - reserved)))
  const width = clamp(preferredWidth || Math.round(clamp(viewport * .32, 368, 472)), 320, max)
  const handle = $('#assistantResize')
  handle.setAttribute('aria-valuemax', max)
  handle.setAttribute('aria-valuenow', width)
  handle.setAttribute('aria-valuetext', width + ' 像素')
  document.body.style.setProperty('--assistant-width', width + 'px')
}

function bindAssistantResize() {
  const handle = $('#assistantResize')
  let drag
  const width = () => Number(handle.getAttribute('aria-valuenow'))
  function resize(value, position = readingPosition()) {
    preferredWidth = Math.round(value)
    syncAssistantWidth()
    if (position) restorePosition(position)
  }
  function save() {
    preferredWidth = width()
    localStorage.setItem(assistantSizeKey, preferredWidth)
  }
  handle.onpointerdown = (event) => {
    if (!event.isPrimary || event.button !== 0) return
    drag = { x: event.clientX, width: width(), position: readingPosition() }
    handle.setPointerCapture(event.pointerId)
    document.body.classList.add('resizing-assistant')
  }
  handle.onpointermove = (event) => {
    if (drag && handle.hasPointerCapture(event.pointerId))
      resize(Math.max(320, drag.width + drag.x - event.clientX), drag.position)
  }
  handle.onlostpointercapture = () => {
    document.body.classList.remove('resizing-assistant')
    if (drag && width() !== drag.width) save()
    drag = null
  }
  handle.ondblclick = () => {
    localStorage.removeItem(assistantSizeKey)
    resize(0)
  }
  handle.onkeydown = (event) => {
    if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) return
    event.preventDefault()
    if (event.key === 'Home') resize(320)
    else if (event.key === 'End') resize(innerWidth)
    else resize(width() + (event.key === 'ArrowLeft' ? 24 : -24))
    save()
  }
}

function showAssistant(open) {
  const panel = $('#assistantPanel')
  const toggle = $('#assistantToggle')
  const changed = panel.hidden === open
  const pos = changed && readingPosition()
  panel.hidden = !open
  document.body.classList.toggle('assistant-open', open)
  if (open && changed) {
    makeReaderRoom('assistant')
    syncAssistantWidth()
    if ($('#translationPreview')) $('#translationPreview').hidden = true
  }
  toggle.setAttribute('aria-expanded', String(open))
  toggle.title = open ? '收起研究助手' : '打开研究助手'
  toggle.setAttribute('aria-label', toggle.title)
  toggle.querySelector('span').textContent = open ? '收起助手' : '研究助手'
  if (pos) restorePosition(pos)
}

function syncAssistantPage() {
  syncAssistantWidth()
  syncMaterials()
  const filter = $('#threadMode')
  if (!filter) return
  filter.value = main.dataset.page === 'last' ? 'paper' : 'all'
  refreshChatHistory()
}

function closeAssistant() {
  showAssistant(false)
  $('#assistantToggle').focus()
}

function resetAssistant() {
  stopWatching()
  assistantChats = []
  assistantId = assistantSelection = null
  $('#assistantPanel').replaceChildren()
  closeAssistant()
  $('#assistantToggle').classList.remove('busy')
}

function toggleAssistant() {
  const panel = $('#assistantPanel')
  if (!panel.hidden) return closeAssistant()
  if (!panel.hasChildNodes()) return chat(globalChat || null)
  showAssistant(true)
  refreshChatHistory()
  $('#toggleThreads')?.focus()
}

function chatDate(activity) {
  return activity ? new Date(activity).toLocaleString('zh-CN', {
    month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit',
  }) : ''
}
function refreshChatHistory() {
  const panel = $('#threadList')
  if (!panel || $('#assistantHistory').hidden) return
  const term = val('threadQuery').toLowerCase()
  const currentItem = main.dataset.page === 'last' ? lastItem : null
  const filter = $('#threadMode')
  filter.querySelector('[value="paper"]').disabled = currentItem === null
  if (currentItem === null && filter.value === 'paper') filter.value = 'all'
  const mode = filter.value
  const rows = assistantChats.filter((c) => {
    if (Boolean(c.archived) !== (mode === 'archived')) return false
    const related = typeof c.related_items === 'string' ? JSON.parse(c.related_items) : c.related_items
    if (mode === 'paper' && c.item !== currentItem && !related?.includes(currentItem)) return false
    if (mode === 'global' && c.kind !== 'GLOBAL') return false
    if (mode === 'selection' && c.kind !== 'SELECTION') return false
    const a = c.locator ? JSON.parse(c.locator) : null
    return !term || [c.renamed_title, c.title, c.first_question, c.paper_title, a?.quote,
      c.chapter_title, currentItem !== null && c.item === currentItem && chapterTitleFor(a)].some((s) => s && String(s).toLowerCase().includes(term))
  })
  panel.innerHTML = rows.map((c) => {
    const a = c.locator ? JSON.parse(c.locator) : null
    const chapter = (currentItem !== null && c.item === currentItem && chapterTitleFor(a)) || c.chapter_title
    const position = anchorPositionLabel(a, chapter)
    const date = chatDate(c.activity)
    const meta = [position || '全局', c.item !== currentItem && c.paper_title].filter(Boolean).join(' · ')
    const title = chatTitle(c)
    const chars = Array.from(title)
    const shortTitle = chars.length > 24 ? chars.slice(0, 24).join('') + '…' : title
    return `<div class="assistant-history-row">
      <button type="button" data-chat="${c.id}" aria-current="${c.id === assistantId}" title="${esc(title)}">
        <strong>${c.pinned ? icon('pinned') : ''}${esc(shortTitle)}</strong><small class="thread-meta"><span title="${esc(meta)}">${esc(meta)}</span>
          <time>${c.running ? '生成中' : esc(date)}</time></small>
      </button>
      <details class="popup"><summary aria-label="管理会话">${icon('more')}</summary>
        <div>${btn('renameChat' + c.id, '重命名', 'subtle')}
        ${btn('pinChat' + c.id, c.pinned ? '取消置顶' : '置顶', 'subtle')}
        ${btn('archiveChat' + c.id, c.archived ? '取消归档' : '归档', 'subtle')}</div>
      </details></div>`
  }).join('') || '<p class="assistant-empty">没有匹配的对话</p>'
  for (const c of rows) {
    panel.querySelector(`[data-chat="${c.id}"]`).onclick = () => {
      $('#toggleThreads').click()
      chat(c.id)
    }
    async function save(change) {
      await api('chats/' + c.id, change, 'PATCH')
      const chats = await api('chats')
      if (!panel.isConnected) return
      assistantChats = chats
      if (change.title && main.dataset.page === 'last') {
        const mark = book.chats.find((entry) => entry.id === c.id)
        if (mark) {
          mark.title = change.title
          sidebar()
          paint()
        }
      }
      if (c.id === assistantId && change.title) {
        $('#assistantTitle').textContent = change.title
        $('#assistantTitle').title = change.title
      }
      refreshChatHistory()
    }
    bind('renameChat' + c.id, () => {
      show(`<form id="renameAssistant" class="stack"><label>会话名称
        <input id="assistantName" maxlength="80" required value="${esc([...chatTitle(c)].slice(0, 80).join(''))}"></label>
        <button class="primary">保存</button></form>`, '重命名会话')
      $('#renameAssistant').onsubmit = async (event) => {
        event.preventDefault()
        await save({ title: val('assistantName') })
        dialog.close()
      }
    })
    bind('pinChat' + c.id, () => save({ pinned: !c.pinned }))
    bind('archiveChat' + c.id, () => save({ archived: !c.archived }))
  }
}

function anchorPositionLabel(a, chapter) {
  if (!a) return ''
  if (a.fmt !== 'PDF') return chapter || '原文选区'
  return [chapter, '第 ' + (a.block + 1) + ' 页'].filter(Boolean).join(' · ')
}

function bindChatHistory(panel, historyState) {
  bind('toggleThreads', () => {
    const historyPanel = $('#assistantHistory')
    historyPanel.hidden = !historyPanel.hidden
    panel.classList.toggle('show-history', !historyPanel.hidden)
    if (historyPanel.hidden) $('#toggleThreads').focus()
    $('#toggleThreads').setAttribute('aria-expanded', String(!historyPanel.hidden))
    if (!historyPanel.hidden) {
      refreshChatHistory()
      $('#threadQuery').focus()
    }
  })
  $('#toggleThreads').setAttribute('aria-expanded', 'false')
  $('#toggleThreads').setAttribute('aria-controls', 'assistantHistory')
  $('#threadQuery').oninput = refreshChatHistory
  $('#threadMode').onchange = refreshChatHistory
  if (historyState) {
    $('#threadMode').value = historyState.filter
    $('#threadQuery').value = historyState.query
    $('#toggleThreads').click()
    $('#threadList').scrollTop = historyState.scrollTop
  }
}

function bindComposer(locator, followup) {
  const input = $('#question')
  if (!input) return
  const scope = $('#scope')
  let previous = '',
    draft = ''
  function updateComposer() {
    const discovery = val('goal') === 'DISCOVER'
    let count = 0
    if (scope) {
      scope.hidden = discovery
      const entire = $('#whole').checked
      const choices = all('.scope')
      choices.forEach((e) => (e.disabled = entire))
      const checked = choices.filter((e) => entire || e.checked)
      count = checked.length
      $('#scopeCount').textContent = entire ? '全部文献' : count ? count + ' 篇' : '未选择'
      $('#scopeCount').title = checked
        .map((e) => e.parentElement.textContent)
        .join('\n')
    }
    $('#publicQuery').hidden = !discovery
    // Never copy a private draft into a public search.
    if (discovery !== (input.dataset.public === 'true')) {
      const old = input.value
      input.value = draft
      draft = old
      input.dataset.public = String(discovery)
    }
    input.placeholder = discovery
      ? '输入公开检索关键词，例如 graph neural networks'
      : '输入问题或研究目标…'
    if (!discovery && (!input.value || input.value === previous)) {
      previous = suggestedQuestion(val('goal'), locator, count, followup)
      input.value = previous
      input.defaultValue = previous
    }
    const needsMaterial = ['ANALYZE', 'RECOMMEND'].includes(val('goal')) && !count
    $('#send').disabled = needsMaterial
    $('#scopePrompt').hidden = !needsMaterial
    if (needsMaterial) $('#scopePrompt').textContent = $('.scope')
      ? '请在上方勾选至少一篇文献。' : '请先在文献库中添加论文。'
    if (needsMaterial && scope) scope.open = true
  }
  if (scope) scope.onchange = updateComposer
  $('#goal').onchange = updateComposer
  updateComposer()
  input.onfocus = () => {
    if (input.value === input.defaultValue) input.select()
  }
  input.onkeydown = (e) => {
    if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
      e.preventDefault()
      if (input.value.trim()) $('#send').click()
    }
  }
  input.oninput = () => {
    input.style.height = 'auto'
    input.style.height = Math.min(180, input.scrollHeight + 2) + 'px'
  }
}

async function chat(id, items = [], goal = 'CHAT', a = null, item = a ? lastItem : null, background = false) {
  const token = ++chatRequest
  const sourceBook = a ? book : null
  const panel = $('#assistantPanel')
  if (!background) showAssistant(true)
  if (!panel.hasChildNodes()) {
    panel.innerHTML = `<div class="assistant-bar"><strong>研究助手</strong>${glyph('closeAssistant','minimize','收起研究助手')}</div>
      <p class="assistant-empty" role="status">正在加载对话…</p>`
    bind('closeAssistant', closeAssistant)
  }
  let list, d
  try {
    [list, d] = await Promise.all([api('chats'), id ? api('chats/' + id) : null])
  } catch (error) {
    if (token === chatRequest && user) {
      if (!panel.querySelector('.thread-scroll')) {
        panel.querySelector('.assistant-empty').outerHTML = `<p class="assistant-empty" role="alert">${esc(error.message)}
          ${btn('retryAssistant', '重试', 'secondary')}</p>`
        bind('retryAssistant', () => chat(id, items, goal, a, item))
      } else notify(error.message)
    }
    return
  }
  if (token !== chatRequest || !user) return
  stopWatching()
  assistantChats = list
  assistantId = id
  const ref = d?.refs.find((r) => !r.message)
  const bound = !!a || !!ref
  if (!bound) globalChat = id
  assistantSelection = a ? { anchor: a, item, goal } : null
  const running = d?.messages.find((m) => ['NEW', 'RUNNING'].includes(m.reply_status))
  const locator = a || (ref ? JSON.parse(ref.locator) : null)
  const sourceItem = ref ? ref.item : item
  if (!background && main.dataset.page === 'last') {
    focusPassage(sourceItem === lastItem && !locator?.region ? locator : null)
  }
  const chapter = (sourceItem === lastItem && main.dataset.page === 'last' && chapterTitleFor(locator)) || ref?.chapter_title
  const position = anchorPositionLabel(locator, chapter)
  const locatorSummary = locator?.region && locator.fmt === 'PDF'
    ? locator.region.pages + ' 页框选'
    : quoteHtml(locator || { quote: '', kind: '' })
  const heading = d ? chatTitle(list.find((c) => c.id === id) || d.chat)
    : bound ? '选区问答' : goal === 'ANALYZE' ? '论文分析' : '研究助手'
  const reader = main.dataset.page === 'last'
  const sameView = id != null && panel.querySelector('.thread-scroll') && panel.dataset.currentChat === String(id)
  const previousScroll = sameView ? panel.querySelector('.thread-scroll') : null
  const preserveScroll = previousScroll && previousScroll.scrollHeight - previousScroll.scrollTop - previousScroll.clientHeight >= 100
  const scrollTop = previousScroll?.scrollTop || 0
  if (locator && $('#tools')) $('#tools').hidden = true
  const historyState = sameView && panel.classList.contains('show-history') && {
    filter: val('threadMode'),
    query: $('#threadQuery').value,
    scrollTop: $('#threadList').scrollTop,
  }
  panel.classList.remove('show-history')
  panel.dataset.currentChat = String(id)
  panel.innerHTML = `
    <div class="assistant-header">
      <div class="assistant-bar">
        <span class="assistant-symbol">${icon('assistant')}</span>
        <strong id="assistantTitle" title="${esc(heading)}">${esc(heading)}</strong>
        ${glyph('toggleThreads', 'recent', '历史对话')}
        ${glyph('newChat', 'edit', '新对话')}
        ${glyph('closeAssistant', 'minimize', '收起研究助手')}
      </div>
      ${locator ? `<div class="assistant-origin">
        <details><summary>${esc([position, ref?.title || sourceBook?.paper.title].filter(Boolean).join(' · ') || '当前选区')}</summary>
        <blockquote>${locatorSummary}</blockquote>
        ${locator.region ? '<small>图像区域仅支持启用视觉输入的模型。</small>' : ''}
        </details>
        ${sourceItem ? btn('origin', '回到原文', 'link', 'back') : '<small>原文已失效</small>'}
      </div>` : ''}
    </div>
    <section id="assistantHistory" aria-label="历史对话" hidden>
      <div class="assistant-filter">${field('threadQuery', '搜索会话', 'search')}
        ${selectField('threadMode', '会话范围', [
          ['paper', '本篇'], ['all', '全部'], ['global', '全局'], ['selection', '选区'], ['archived', '归档'],
        ], reader ? 'paper' : 'all')}
      </div>
      <div id="threadList"></div>
    </section>
    <div class="thread-scroll" tabindex="0" aria-label="对话消息"><div class="dialogue">
      <div class="messages">${d ? d.messages.map((m) => renderMessage(m, d)).join('') + (running ? progressHtml() : '') + taskDetails(d)
        : bound ? '' : '<div class="hint"><h2>想探讨什么问题？</h2><p>只读取本轮授权的文献</p></div>'}</div>
    </div></div>
    <footer class="composer-dock">${running ? btn('stopReply', '停止生成', 'secondary', 'stop')
      : !ref || ref.item ? compose(bound, items, goal) : ''}</footer>`
  $('#assistantToggle').classList.toggle('busy', !!running)
  const isCurrent = () => token === chatRequest && !!user
  const continueChat = (next) => chat(next, [], 'CHAT', null, null, panel.hidden)
  if (new URL(location.href).searchParams.has('chat')) history.replaceState(null, '', '/?chat=' + (id || ''))
  bind('closeAssistant', closeAssistant)
  bindChatHistory(panel, historyState)
  if ($('#model') && $('#readerModel') && bound) $('#model').value = val('readerModel')
  bindComposer(locator, !!id)
  bind('newChat', () => {
    const draft = main.dataset.page === 'last' && assistantSelection?.item === lastItem &&
      assistantSelection.anchor.hash === book.view.hash ? assistantSelection : null
    return chat(null, [], draft?.goal || 'CHAT', draft?.anchor || null)
  })
  bind('origin', async () => {
    if (main.dataset.page !== 'last' || lastItem !== sourceItem || book.view.fmt !== locator.fmt)
      await read(sourceItem, locator.fmt)
    if (matchMedia('(max-width: 1000px)').matches) closeAssistant()
    await jump(locator)
  })
  for (let r of d?.refs || []) bind('ref' + r.id, () => read(r.item))
  all('.external').forEach(
    (el) =>
      (el.onclick = async () => {
        let item = await api('import', { input: el.dataset.url })
        lib = await api('library')
        read(item)
      }),
  )
  for (let t of d?.messages || [])
    for (let k of ['retry', 'revoke'])
      bind(k + t.id, async () => {
        await api(`chats/${id}/messages/${t.id}/${k}`, {})
        if (isCurrent()) await continueChat(id)
      })
  if (running)
    bind('stopReply', async () => {
      await api('chats/' + id + '/messages/' + running.id + '/cancel', {})
      if (isCurrent()) await continueChat(id)
    })
  bind('send', async (e) => {
    if (!isCurrent()) return
    let b = e.currentTarget
    b.disabled = true
    b.querySelector('span').textContent = '发送中…'
    let question = val('question')
    try {
      let next = await api('ask', {
        chat: id,
        item,
        anchor: a,
        chapter: a ? chapter || chapterTitleFor(a) || null : null,
        question,
        goal: val('goal'),
        items:
          val('goal') === 'DISCOVER' || $('#whole')?.checked
            ? []
            : all('.scope:checked').map((x) => +x.value),
        library: val('goal') !== 'DISCOVER' && !!$('#whole')?.checked,
        model: modelId('model'),
      })
      if (!isCurrent()) return
      if (a && book === sourceBook && main.dataset.page === 'last' && lastItem === item) {
        book.chats.push({ id: next, locator: JSON.stringify(a), title: question })
        sidebar()
        paint()
      }
      await continueChat(next)
    } finally {
      b.disabled = false
      b.querySelector('span').textContent = '发送'
    }
  })
  const scroll = panel.querySelector('.thread-scroll')
  scroll.scrollTop = preserveScroll ? scrollTop : scroll.scrollHeight
  if (running) watchReply(id, running.id, isCurrent, continueChat, scroll)
  if (!panel.hidden && !running && !sameView) $('#toggleThreads').focus({ preventScroll: true })
}
