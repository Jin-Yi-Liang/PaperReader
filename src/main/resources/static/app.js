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
const options = (arr, selected) =>
  arr
    .map(
      ([id, label]) =>
        `<option value="${esc(id)}" ${String(id) === String(selected) ? 'selected' : ''}>${esc(label)}</option>`,
    )
    .join('')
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
  clearTimeout(poll)
  if ($('#tools') && mode === 'floating') $('#tools').hidden = true
  dialog.className = mode
  $('dialog .modal-head b').innerHTML = (mode === 'floating' ? icon('drag') : '') + esc(title)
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
  CSS.highlights?.clear()
  document.body.classList.toggle('in-reader', active === 'last')
  document.body.classList.toggle('signed', !!user)
  document.body.classList.remove('drawer')
  $('#filters').innerHTML = ''
  $('#showcase').hidden = !!user
  syncMotion()
  dialog.close()
  clearTimeout(poll)
  main.innerHTML = html
  main.dataset.page = active || ''
  all('nav button').forEach((e) => e.classList.toggle('active', e.id === active))
  window.scrollTo(0, 0)
}
function login() {
  sessionEpoch++
  loading++
  chatRequest++
  clearTimeout(saveTimer)
  CSS.highlights?.clear()
  user = lib = models = book = globalChat = lastItem = selection = null
  $('nav').hidden = true
  $('#identity').replaceChildren()
  document.body.classList.remove('compact')
  page(`<div class="login">
 <img src="/brand.svg" width="36" height="36" alt="PaperReader">
 <h1>欢迎回来</h1><p>登录你的 PaperReader 文献库</p>
 <form id="credentials">
 <label>用户名<input id="username" required placeholder="你的用户名" autocomplete="username"></label>
 <label>密码<input id="password" required type="password" placeholder="至少 8 个字符" autocomplete="current-password"></label>
 <button class="primary" id="signin">登录</button></form>
 <p><span id="authHint">还没有账号？</span>${btn('signup', '注册', 'link')}</p></div>`)
  let registering = false
  bind('signup', () => {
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
    try {
      await api(registering ? 'register' : 'login', {
        username: val('username'),
        password: $('#password').value,
      })
      await start()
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
  $('nav').hidden = false
  $('#identity').innerHTML =
    `<span class="avatar">${esc([...user.profile.username][0].toUpperCase())}</span><b>${esc(user.profile.username)}</b>${glyph('logout', 'logout', '退出登录')}`
  bind('logout', async () => {
    await savePosition()
    await api('logout', {})
    history.replaceState(null, '', '/')
    login()
  })
  const url = new URL(location.href)
  const requested = Number(url.searchParams.get('read'))
  lastItem = lib.items.find((i) => i.id === requested)?.id || lib.items.find((i) => i.opened)?.id
  if (requested && requested === lastItem) await read(lastItem, url.searchParams.get('fmt'))
  else await library()
}
function modelSelect(id = 'model') {
  let current = models.configs.find((m) => m.is_default)?.model || models.system
  return `<select aria-label="本轮模型" id="${id}">${options([['', current ? '默认 · ' + current + (models.vision.includes(current) ? ' · 视觉' : '') : '选择模型'], [0, models.system || '系统模型未配置'], ...models.configs.map((c) => [c.id, c.model + ' #' + c.id + (models.vision.includes(c.model) ? ' · 视觉' : '')])])}</select>`
}
const modelId = (id) => (val(id) ? Number(val(id)) : null)
function navigation() {
  let labels = {
    library: '文献库',
    recent: '最近阅读',
    last: '继续阅读',
    chat: '研究助手',
    blog: '开发日志',
    settings: '设置',
  }
  for (let [id, label] of Object.entries(labels)) {
    let slot = $(['blog', 'settings'].includes(id) ? '#aux' : '#workspace')
    slot.insertAdjacentHTML('beforeend', btn(id, label, 'nav-link', id))
    $('#' + id).title = label
  }
  $('#collapse').innerHTML = icon('menu')
  bind('collapse', () =>
    document.body.classList.toggle(matchMedia('(max-width: 850px)').matches ? 'drawer' : 'compact'),
  )
  document.addEventListener('keydown', (e) => {
    if (dialog.open || e.target.closest('input,select,textarea')) return
    if (e.key === 'Escape') {
      if ($('#translationPreview') && !$('#translationPreview').hidden)
        $('#translationPreview').hidden = true
      else if ($('.reader aside')) closePanel()
      document.body.classList.remove('drawer')
    }
    if ((e.key === '/' || ((e.metaKey || e.ctrlKey) && e.key === 'k')) && $('#search')) {
      e.preventDefault()
      $('#search').focus()
    }
  })
  $('dialog form button').innerHTML = icon('close')
  dialog.onclose = () => {
    if (dialog.open) return
    chatRequest++
    clearTimeout(poll)
    $('#connector').style.display = 'none'
    dialog.removeAttribute('style')
    $('dialog section').replaceChildren()
  }
  bind('library', () => library())
  bind('recent', () => library(true))
  bind('settings', settings)
  bind('last', () => (lastItem ? read(lastItem) : notify('请先从文献库打开一篇论文')))
  bind('chat', () => {
    document.body.classList.remove('drawer')
    chat(globalChat || null)
  })
  bind('blog', blog)
  document.addEventListener('click', (e) => {
    if (e.target.closest('#filters .shortcuts')) document.body.classList.remove('drawer')
    if (!e.target.closest('header')) document.body.classList.remove('drawer')
    all('.popup[open]').forEach((d) => {
      if (!d.contains(e.target)) d.open = false
    })
  })
}
window.addEventListener('DOMContentLoaded', () => {
  navigation()
  start()
})
