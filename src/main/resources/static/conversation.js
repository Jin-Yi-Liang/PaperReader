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
  if (!state) return ''
  const actions = []
  if (state !== 'DONE') actions.push(`<small>${statusLabels[state]}</small>`)
  if (m.revoked) actions.push('<small>授权已失效</small>')
  else {
    if (state === 'RUNNING') actions.push(btn('cancel' + m.id, '取消', 'subtle'))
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

function renderMessage(m, d) {
  let ai = m.role_name === 'assistant'
  return `<div class="${ai ? 'answer' : 'question'}"><small>${ai ? 'AI 回答' : '我的提问'}</small><div class="prose">${ai ? answerHtml(m.body) : mathProse(m.body)}</div>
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
 ${lib.items
   .filter((i) => i.active !== false)
   .map(
     (i) =>
       `<label><input type="checkbox" class="scope" value="${i.id}" ${items.includes(i.id) ? 'checked' : ''}>${esc(i.title)}</label>`,
   )
   .join('')}</details>`
  }
 <small id="publicQuery" hidden>问题将作为公开检索词发送至 arXiv。请勿填写私人内容。</small>
 <textarea id="question" placeholder="输入问题或研究目标…"></textarea>
 <div class="row">${modelSelect()}<select aria-label="任务类型" id="goal">${options(goals, goal)}</select>${btn('send', '发送', 'primary', 'send')}</div></div>`
}
function tether(a) {
  let svg = $('#connector'),
    line = $('#connector line'),
    r = range(a)
  if (!r || !dialog.open) {
    svg.style.display = 'none'
    return
  }
  let origin = r.getBoundingClientRect(),
    box = dialog.getBoundingClientRect()
  svg.style.display = 'block'
  line.setAttribute('x1', origin.left + origin.width / 2)
  line.setAttribute('y1', origin.top + origin.height / 2)
  line.setAttribute('x2', box.left + box.width / 2)
  line.setAttribute('y2', box.top + box.height / 2)
}
function floatBy(a) {
  let r = range(a),
    handle = $('.modal-head')
  if (!r) return
  let origin = r.getBoundingClientRect()
  function move(x, y) {
    dialog.style.margin = '0'
    dialog.style.left = Math.max(4, Math.min(innerWidth - dialog.offsetWidth - 4, x)) + 'px'
    dialog.style.top = Math.max(4, Math.min(innerHeight - dialog.offsetHeight - 4, y)) + 'px'
    tether(a)
  }
  move(
    dialog.style.left ? dialog.offsetLeft : innerWidth - dialog.offsetWidth - 36,
    dialog.style.top ? dialog.offsetTop : origin.top - 35,
  )
  handle.onpointerdown = (e) => {
    if (e.target.closest('button') || !dialog.classList.contains('floating')) return
    let x = e.clientX - dialog.offsetLeft,
      y = e.clientY - dialog.offsetTop
    handle.setPointerCapture(e.pointerId)
    handle.onpointermove = (e) => move(e.clientX - x, e.clientY - y)
    handle.onlostpointercapture = () => (handle.onpointermove = null)
  }
}
let chatRequest = 0
async function chat(id, items = [], goal = 'CHAT', a = null, inPage = false) {
  clearTimeout(poll)
  let token = ++chatRequest
  let wasOpen = !inPage && dialog.open
  let list = await api('chats'),
    d = id ? await api('chats/' + id) : null
  if (token !== chatRequest || !user || (wasOpen && !dialog.open)) return
  let ref = d?.refs.find((r) => !r.message),
    bound = !!a || !!ref
  if (!bound) globalChat = id
  let running = d?.messages.some((m) => ['NEW', 'RUNNING'].includes(m.reply_status))
  let locator = a || (ref ? JSON.parse(ref.locator) : null)
  let floating = !inPage && bound && $('.page') && (!ref || ref.item === lastItem) && range(locator)
  let html = `<div class="row chatbar">${btn('newChat', '新对话', 'subtle', 'add')}<select aria-label="历史对话" id="past">${options([['', '历史对话'], ...list.map((x) => [x.id, (x.kind === 'GLOBAL' ? '全局' : '选区') + ' · ' + x.title])], id)}</select></div>`
  if (locator?.region)
    html +=
      '<small>图像区域 · 仅支持启用视觉输入的模型。' +
      (locator.fmt === 'PDF' ? '发送区域图像和页码。' : '图片和当前对象的文字将一并发送。') +
      '</small>'
  else if (locator && ['figure', 'page'].includes(locator.kind))
    html += '<small>当前仅使用提取文字。需要识别图像时，请使用框选功能。</small>'
  if (bound)
    html += `<blockquote>${locator.region && locator.fmt === 'PDF' ? '第 ' + (locator.block + 1) + ' 页起 · ' + locator.region.pages + ' 页选区' : quoteHtml(locator)}</blockquote>${ref ? (ref.item ? btn('origin', '回到原文', 'link', 'back') : '原文已失效') : ''}`
  html += `<div class="messages">${d ? d.messages.map((m) => renderMessage(m, d)).join('') + taskDetails(d) : bound ? '' : '<div class="hint">' + icon('chat') + (inPage ? '' : '<h2>研究助手</h2>') + '<p>全局对话只读取本轮授权的文献。</p></div>'}</div>`
  if (!running && (!ref || ref.item)) html += compose(bound, items, goal)
  if (!floating) {
    dialog.removeAttribute('style')
    $('#connector').style.display = 'none'
  }
  if (inPage) {
    if (main.dataset.page !== 'chat') {
      compactBeforeAssistant = document.body.classList.contains('compact')
      document.body.classList.add('compact')
    }
    page(
      '<section class="standard"><div class="toolbar"><div class="row">' +
        glyph('backHome', 'back', '返回文献列表') +
        '<h1>研究助手</h1></div></div>' +
        html +
        '</section>',
      'chat',
    )
  } else {
    show(html, bound ? '选区问答' : '研究助手', floating ? 'floating' : 'wide')
  }
  const isCurrent = () =>
    token === chatRequest && (inPage ? main.dataset.page === 'chat' : dialog.open)
  const continueChat = (next) => chat(next, [], 'CHAT', null, inPage)
  if (floating) floatBy(locator)
  if ($('#model') && $('#readerModel') && bound) $('#model').value = val('readerModel')
  if ($('#question')) {
    const field = $('#question'),
      scope = $('#scope')
    let previous = '',
      draft = ''
    function updateComposer() {
      const discovery = val('goal') === 'DISCOVER'
      let count = 0
      if (scope) {
        scope.hidden = discovery
        const entire = $('#whole').checked
        all('.scope').forEach((e) => (e.disabled = entire))
        const checked = all('.scope:checked')
        count = entire ? all('.scope').length : checked.length
        $('#scopeCount').textContent = entire ? '全部文献' : count ? count + ' 篇' : '未选择'
        $('#scopeCount').title = (entire ? all('.scope') : checked)
          .map((e) => e.parentElement.textContent)
          .join('\n')
      }
      $('#publicQuery').hidden = !discovery
      // Never copy a private draft into a public search.
      if (discovery !== (field.dataset.public === 'true')) {
        const old = field.value
        field.value = draft
        draft = old
        field.dataset.public = String(discovery)
      }
      field.placeholder = discovery
        ? '输入公开检索关键词，例如 graph neural networks'
        : '输入问题或研究目标…'
      if (!discovery && (!field.value || field.value === previous)) {
        previous = suggestedQuestion(val('goal'), locator, count, !!id)
        field.value = previous
      }
      $('#send').disabled = ['ANALYZE', 'RECOMMEND'].includes(val('goal')) && !count
    }
    if (scope) scope.onchange = updateComposer
    $('#goal').onchange = updateComposer
    updateComposer()
  }
  $('#past').onchange = (e) => continueChat(+e.target.value || null)
  bind('newChat', () => continueChat(null))
  bind('origin', async () => {
    await read(ref.item, locator.fmt)
    jump(locator)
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
    for (let k of ['cancel', 'retry', 'revoke'])
      bind(k + t.id, async () => {
        await api(`chats/${id}/messages/${t.id}/${k}`, {})
        await continueChat(id)
      })
  bind('send', async (e) => {
    let b = e.currentTarget
    b.disabled = true
    let question = val('question')
    try {
      let next = await api('ask', {
        chat: id,
        item: a ? lastItem : null,
        anchor: a,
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
      if (a && $('.page')) {
        book.chats.push({ id: next, locator: JSON.stringify(a), title: question })
        sidebar()
        paint()
      }
      await continueChat(next)
    } finally {
      b.disabled = false
    }
  })
  if (!inPage) dialog.scrollTop = dialog.scrollHeight
  if (running)
    poll = setTimeout(() => {
      if (isCurrent() && $('#past')) continueChat(id)
    }, 700)
}
