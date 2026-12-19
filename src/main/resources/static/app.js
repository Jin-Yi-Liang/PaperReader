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
  `<button id="${id}" class="${style}">${symbol ? icon(symbol) : ''}<span>${esc(label)}</span></button>`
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
  if (active !== 'last' && user) {
    loading++
    clearTimeout(saveTimer)
    savePosition()
    history.replaceState(null, '', '/')
  }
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
 <h1>登录 PaperReader</h1>
 <form id="credentials">
 <label>用户名<input id="username" required placeholder="你的用户名" autocomplete="username"></label>
 <label>密码<input id="password" required type="password" placeholder="至少 8 个字符" autocomplete="current-password"></label>
 <button class="primary" id="signin">登录</button></form>
 <p>还没有账号？${btn('signup', '注册', 'link')}</p></div>`)
  $('#credentials').onsubmit = async (e) => {
    e.preventDefault()
    await enter('login')
  }
  bind('signup', () => enter('register'))
  async function enter(action) {
    await api(action, { username: val('username'), password: $('#password').value })
    await start()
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
  let url = new URL(location.href)
  lastItem = Number(url.searchParams.get('read')) || lib.items.find((i) => i.opened)?.id
  if (url.searchParams.has('read') && lib.items.some((i) => i.id === lastItem))
    await read(lastItem, url.searchParams.get('fmt'))
  else await library()
}
function modelSelect(id = 'model') {
  let current = models.configs.find((m) => m.is_default)?.model || models.system
  return `<select aria-label="本轮模型" id="${id}">${options([['', current ? '默认 · ' + current + (models.vision.includes(current) ? ' · 视觉' : '') : '选择模型'], [0, models.system || '系统模型未配置'], ...models.configs.map((c) => [c.id, c.model + ' #' + c.id + (models.vision.includes(c.model) ? ' · 视觉' : '')])])}</select>`
}
const modelId = (id) => (val(id) ? Number(val(id)) : null)
function navigation() {
  let labels = {
    recent: '最近阅读',
    library: '我的文献',
    shared: '共享论文',
    last: '阅读室',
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
  bind('recent', () => library(false, true))
  bind('shared', () => library(true))
  bind('settings', settings)
  bind('last', () => (lastItem ? read(lastItem) : notify('请先从文献库打开一篇论文')))
  bind('chat', () => {
    document.body.classList.remove('drawer')
    chat(globalChat || null)
  })
  bind('blog', blog)
  document.addEventListener('click', (e) => {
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
