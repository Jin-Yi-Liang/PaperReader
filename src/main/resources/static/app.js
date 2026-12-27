'use strict'
const $ = (s) => document.querySelector(s),
  all = (s) => [...document.querySelectorAll(s)],
  main = $('main'),
  dialog = $('dialog')
const esc = (v) =>
  String(v ?? '')
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
const btn = (id, label, style = '', symbol = '') =>
  `<button id="${id}" class="${style}" aria-label="${esc(label)}">${symbol ? icon(symbol) : ''}<span>${esc(label)}</span></button>`
const glyph = (id, symbol, label) =>
  `<button id="${id}" class="icon" title="${esc(label)}" aria-label="${esc(label)}">${icon(symbol)}</button>`
function selectField(id, label, choices, selected) {
  const options = choices.map(([value, text]) =>
    `<option value="${esc(value)}" ${String(value) === String(selected) ? 'selected' : ''}>${esc(text)}</option>`
  ).join('')
  return `<select id="${id}" aria-label="${esc(label)}">
    <button type="button"><selectedcontent></selectedcontent></button>${options}</select>`
}
const field = (id, placeholder, type = 'text') =>
  `<input id="${id}" type="${type}" aria-label="${esc(placeholder)}" placeholder="${esc(placeholder)}">`
const val = (id) => $('#' + id).value.trim(),
  bind = (id, fn) => {
    let e = $('#' + id)
    if (e) e.onclick = fn
  }
let sessionEpoch = 0
let user, lib, models, book, globalChat, lastItem, timer, saveTimer, poll, selection
function notify(text) {
  let n = $('#notice')
  ;(dialog.open ? dialog : document.body).append(n)
  n.hidden = false
  n.textContent = text
  clearTimeout(timer)
  timer = setTimeout(() => (n.hidden = true), 4200)
}
window.onunhandledrejection = (e) => notify(e.reason.message)
async function api(path, data, method) {
  const epoch = sessionEpoch
  const r = await fetch('/api/' + path, {
    method: method || (data ? 'POST' : 'GET'),
    headers: {
      'X-Reader': '1',
      ...(data instanceof FormData ? {} : { 'Content-Type': 'application/json' }),
    },
    body: data instanceof FormData ? data : JSON.stringify(data),
  })
  if (epoch !== sessionEpoch) throw Error('会话已切换，请重新操作')
  if (r.status === 401) {
    login()
    if (path === 'me') return null
    throw Error('请登录')
  }
  let s = await r.text()
  if (epoch !== sessionEpoch) throw Error('会话已切换')
  let o = s ? JSON.parse(s) : null
  if (!r.ok) throw Error(o?.error || '请求失败')
  return o
}
const del = (path) => api(path, undefined, 'DELETE')
function show(html, title = '', mode = '') {
  dialog.className = mode
  $('dialog .modal-head b').innerHTML = esc(title)
  $('dialog section').innerHTML = html
  if (!dialog.open) {
    dialog.removeAttribute('style')
    dialog.showModal()
  }
  dialog.scrollTop = 0
}
function page(html, active) {
  if (active !== 'last') document.title = 'PaperReader · 论文阅读室'
  if (active !== 'last' && user) {
    loading++
    clearTimeout(saveTimer)
    savePosition()
    history.replaceState(null, '', '/')
  }
  pdfReader?.close()
  pdfReader = null
  focusPassage(null)
  CSS.highlights?.clear()
  document.body.classList.toggle('in-reader', active === 'last')
  document.body.classList.toggle('signed', !!user)
  document.body.classList.remove('drawer')
  $('#showcase').hidden = !!user
  syncMotion()
  dialog.close()
  // Move the same launcher between the floating position and the reader's tool rail.
  const launcher = $('#assistantToggle')
  main.innerHTML = html
  main.dataset.page = active || ''
  if (active === 'last') $('.rail').append(launcher)
  else $('#assistantPanel').after(launcher)
  launcher.hidden = !user
  syncAssistantPage()
  bind('backHome', () => library())
  if (active !== 'library') renderFolderNav()
  for (const id of ['blog', 'settings']) {
    const entry = $('#sidebar-' + id)
    entry?.classList.toggle('active', active === id)
    if (active === id) entry?.setAttribute('aria-current', 'page')
    else entry?.removeAttribute('aria-current')
  }
  syncSidebarButton()
  window.scrollTo(0, 0)
}
function login() {
  sessionEpoch++
  loading++
  chatRequest++
  clearTimeout(saveTimer)
  CSS.highlights?.clear()
  user = lib = models = book = globalChat = lastItem = selection = null
  $('#sidebarNav').hidden = true
  $('#workspace').replaceChildren()
  $('#identity').replaceChildren()
  resetAssistant()
  collapsedFolders.clear()
  document.body.classList.remove('compact')
  page(`<div class="login">
 <img src="/brand.svg" width="36" height="36" alt="PaperReader">
 <h1>欢迎回来</h1><p>登录你的 PaperReader 文献库</p>
 <form id="credentials">
 <label>用户名<input id="username" required placeholder="你的用户名" autocomplete="username"></label>
 <label>密码<input id="password" required type="password" placeholder="至少 8 个字符" autocomplete="current-password"></label>
 <p id="authError" role="alert" hidden></p><button class="primary" id="signin">登录</button></form>
 <p><span id="authHint">还没有账号？</span>${btn('signup', '注册', 'link')}</p></div>`)
  let registering = false
  bind('signup', () => {
    $('#authError').hidden = true
    registering = !registering
    $('.login h1').textContent = registering ? '创建账号' : '欢迎回来'
    $('.login h1+p').textContent = registering
      ? '开始整理你的论文和阅读笔记'
      : '登录你的 PaperReader 文献库'
    $('#signin').textContent = registering ? '注册并登录' : '登录'
    $('#authHint').textContent = registering ? '已有账号？' : '还没有账号？'
    $('#signup span').textContent = registering ? '返回登录' : '注册'
    $('#signup').setAttribute('aria-label', $('#signup span').textContent)
    $('#password').autocomplete = registering ? 'new-password' : 'current-password'
    $('#username').focus()
  })
  $('#credentials').onsubmit = async (e) => {
    e.preventDefault()
    const submit = $('#signin'),
      toggle = $('#signup')
    submit.disabled = toggle.disabled = true
    $('#authError').hidden = true
    try {
      await api(registering ? 'register' : 'login', {
        username: val('username'),
        password: $('#password').value,
      })
      await start()
    } catch (error) {
      const status = $('#authError')
      if (status) {
        status.hidden = false
        status.textContent = error.message
      }
    } finally {
      submit.disabled = toggle.disabled = false
    }
  }
}
async function start() {
  user = await api('me')
  if (!user) return
  models = await api('models')
  lib = await api('library')
  $('#sidebarNav').hidden = false
  const username = esc(user.profile.username)
  const initial = esc([...user.profile.username][0].toUpperCase())
  $('#identity').innerHTML =
    `<span id="identity-avatar" class="avatar" aria-hidden="true">${initial}</span><b title="${username}">${username}</b>${glyph('sidebar-logout', 'logout', '退出登录')}<button id="sidebar-account" class="avatar" title="展开账号" aria-label="展开账号：${username}" aria-controls="sidebarNav">${initial}</button>`
  bind('sidebar-logout', signOut)
  bind('sidebar-account', () => {
    $('#collapse').focus()
    $('#collapse').click()
  })
  document.body.classList.remove('compact', 'drawer')
  currentFolder = RECENT
  const url = new URL(location.href)
  if (url.searchParams.has('blog')) {
    const post = url.searchParams.get('blog')
    return post ? blogDetail(post) : blog()
  }
  if (url.searchParams.has('chat')) {
    const id = Number(url.searchParams.get('chat'))
    try {
      await library()
      history.replaceState(null, '', '/?chat=' + (id || ''))
      return await chat(id || null)
    } catch (e) {
      if (!user) return
      notify(e.message)
    }
  }
  const requested = Number(url.searchParams.get('read'))
  lastItem = lib.items.find((i) => i.id === requested)?.id || lib.items.find((i) => i.opened)?.id
  if (requested && requested === lastItem) await read(lastItem, url.searchParams.get('fmt'))
  else {
    await library()
    syncSidebarButton()
  }
}
function modelSelect(id = 'model') {
  const current = models.configs.find((m) => m.is_default)?.model || models.system
  const vision = (model) => models.vision.includes(model) ? ' · 视觉' : ''
  return selectField(id, id === 'readerModel' ? '翻译模型' : '本轮模型', [
    ['', current ? '默认 · ' + current + vision(current) : '选择模型'],
    [0, models.system || '系统模型未配置'],
    ...models.configs.map((c) => [c.id, c.model + ' #' + c.id + vision(c.model)]),
  ])
}
const modelId = (id) => (val(id) ? Number(val(id)) : null)
function syncSidebarButton() {
  const mobile = matchMedia('(max-width: 850px)').matches
  const expanded = mobile
    ? document.body.classList.contains('drawer')
    : !document.body.classList.contains('compact')
  const label = expanded ? '收起侧栏' : '展开侧栏'
  const button = $('#collapse')
  button.setAttribute('aria-expanded', String(expanded))
  button.setAttribute('aria-label', label)
  button.title = label
}
async function signOut() {
  await savePosition()
  await api('logout', {})
  history.replaceState(null, '', '/')
  login()
}
function navigation() {
  bindAssistantResize()
  $('#assistantToggle').innerHTML = icon('assistant') + '<span>研究助手</span>'
  $('#assistantToggle').title = '打开研究助手'
  bind('assistantToggle', toggleAssistant)
  const sidebarLinks = [
    ['blog', '开发日志', blog],
    ['settings', '设置', settings],
  ]
  for (const [id, label, action] of sidebarLinks) {
    const button = 'sidebar-' + id
    $('#aux').insertAdjacentHTML('beforeend', btn(button, label, 'nav-link', id))
    $('#' + button).title = label
    bind(button, action)
  }
  matchMedia('(max-width: 850px)').addEventListener('change', syncSidebarButton)
  window.addEventListener('resize', () => {
    $('.question-list:popover-open')?.hidePopover()
    if (!$('#assistantPanel').hidden) {
      makeReaderRoom('assistant')
      syncAssistantWidth()
    } else if (main.dataset.page === 'last' && innerWidth < 1120 && !$('#chapterPane').hidden) closePanel()
  })
  $('#collapse').innerHTML = icon('menu')
  bind('collapse', () => {
    document.body.classList.toggle(matchMedia('(max-width: 850px)').matches ? 'drawer' : 'compact')
    syncSidebarButton()
    syncAssistantWidth()
  })
  document.addEventListener('keydown', (e) => {
    if (dialog.open || e.isComposing) return
    if (e.key === 'Escape' && $('.question-list:popover-open')) return
    // Escape should dismiss an open picker before its containing panel.
    if (e.key === 'Escape' && CSS.supports('selector(:open)') && e.target.closest('select:open')) return
    if (e.key === 'Escape' && e.target.closest('.popup[open]')) {
      const popup = e.target.closest('.popup')
      popup.open = false
      popup.querySelector('summary').focus()
      return
    }
    if (e.key === 'Escape' && !$('#assistantPanel').hidden) {
      if ($('#assistantHistory') && !$('#assistantHistory').hidden) {
        $('#toggleThreads').click()
        $('#toggleThreads').focus()
      } else closeAssistant()
      return
    }
    if (e.target.closest('input,select,textarea')) return
    if (e.key === 'Escape') {
      if ($('#translationPreview') && !$('#translationPreview').hidden)
        $('#translationPreview').hidden = true
      else if ($('#chapterPane') && !$('#chapterPane').hidden) toggleChapters(false)
      else if ($('.reader aside')) closePanel()
      document.body.classList.remove('drawer')
      syncSidebarButton()
    }
    if ((e.key === '/' || ((e.metaKey || e.ctrlKey) && e.key === 'k')) && $('#search') && !$('#toggleLibrarySearch').closest('[hidden]')) {
      e.preventDefault()
      if ($('#catalogSearchBar')?.hidden) $('#toggleLibrarySearch')?.click()
      else $('#search').focus()
    }
  })
  $('dialog form button').innerHTML = icon('close')
  dialog.onclose = () => {
    if (dialog.open) return
    dialog.removeAttribute('style')
    $('dialog section').replaceChildren()
  }
  document.addEventListener('click', (e) => {
    if (!e.target.closest('header')) {
      document.body.classList.remove('drawer')
      syncSidebarButton()
    }
    all('.popup[open]').forEach((d) => {
      if (!d.contains(e.target)) d.open = false
    })
  })
}
window.addEventListener('DOMContentLoaded', () => {
  navigation()
  start()
})
