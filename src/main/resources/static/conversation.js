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
  return (
    `<details class="runs" ${['FAILED', 'RUNNING'].includes(d.tasks.at(-1)?.status) ? 'open' : ''}><summary>任务与运行记录</summary>` +
    d.tasks
      .map(
        (t) => `<div class="entry">
 <div class="row"><b>${esc(t.model_name)}</b><small>${statusLabels[t.status]} ${t.revoked ? '· 授权失效' : errors[t.error_code] || ''}</small>
 ${t.status === 'RUNNING' ? btn('cancel' + t.id, '取消', 'subtle') : !t.revoked && ['FAILED', 'CANCELLED'].includes(t.status) ? btn('retry' + t.id, '重试', 'secondary') : ''}
 ${t.revoked ? '' : btn('revoke' + t.id, '撤销授权', 'subtle')}</div>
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
function renderMessage(m, d) {
  let ai = m.role_name === 'assistant'
  return `<div class="${ai ? 'answer' : 'question'}"><small>${ai ? 'AI 回答' : '我的提问'}</small><div class="prose">${esc(m.body)}</div>
 ${d.refs
   .filter((r) => r.message === m.id)
   .map((r) =>
     r.item
       ? btn('ref' + r.id, '[' + r.item + '] ' + r.title, 'source', 'file')
       : '<small>原文已失效 · ' + esc(r.title) + '</small>',
   )
   .join('')}
 ${d.external
   .filter((r) => r.message === m.id)
   .map(
     (r) =>
       `<div class="row entry"><a rel="noreferrer" target="_blank" href="${esc(r.url)}">${esc(r.title)} ↗</a><button class="external secondary" data-url="${esc(r.url)}">加入文献库</button></div>`,
   )
   .join('')}</div>`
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
  let preset = {
    ANALYZE: '概括研究问题、方法与局限，并给出来源。',
    RECOMMEND: '请推荐下一篇值得阅读的论文，说明与当前研究的关系和理由。',
    EXPLAIN: '请依据原文解释选中内容，注明信息不足的地方。',
  }
  return `<div class="composer">${
    bound
      ? ''
      : `<details id="scope" ${items.length ? 'open' : ''}><summary>授权材料 · <span id="scopeCount"></span></summary>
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
 <textarea id="question" placeholder="输入问题或研究目标…">${esc(preset[goal])}</textarea>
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
  let running = d?.tasks.some((t) => t.status === 'RUNNING')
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
    html += `<blockquote>${locator.region && locator.fmt === 'PDF' ? '第 ' + (locator.block + 1) + ' 页起 · ' + locator.region.pages + ' 页选区' : esc(locator.quote)}</blockquote>${ref ? (ref.item ? btn('origin', '回到原文', 'link', 'back') : '原文已失效') : ''}`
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
  if ($('#scope')) {
    function updateScope() {
      let entire = $('#whole').checked
      all('.scope').forEach((e) => (e.disabled = entire))
      let count = all('.scope:checked').length
      $('#scopeCount').textContent = entire ? '全部文献' : count ? count + ' 篇' : '未选择'
    }
    $('#scope').onchange = updateScope
    updateScope()
    $('#goal').onchange = () => {
      $('#publicQuery').hidden = val('goal') !== 'DISCOVER'
    }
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
  for (let t of d?.tasks || [])
    for (let k of ['cancel', 'retry', 'revoke'])
      bind(k + t.id, async () => {
        await api('tasks/' + t.id + '/' + k, {})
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
        items: all('.scope:checked').map((x) => +x.value),
        library: !!$('#whole')?.checked,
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
