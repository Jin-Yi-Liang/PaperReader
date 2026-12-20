const names = () =>
  lib.folders.map((f) => {
    let parts = [f.name],
      parent = f.parent
    while (parent) {
      let p = lib.folders.find((x) => x.id === parent)
      if (!p) break
      parts.unshift(p.name)
      parent = p.parent
    }
    return [f.id, parts.join(' / ')]
  })
let recent = false
function categories(id) {
  let html = ''
  for (let type of ['folder', 'tag']) {
    let rows = type === 'folder' ? names() : lib.tags.map((x) => [x.id, x.name])
    html +=
      `<div class="row between"><h3>${type === 'folder' ? '文件夹' : '标签'}</h3>${btn(type + 'new', '新建', 'subtle', 'add')}</div>` +
      rows
        .map(
          ([k, n]) =>
            `<div class="row entry"><label class="grow">${id ? `<input type="checkbox" data-link="${type}" value="${k}" ${lib[type + 'sOf'].some((r) => r.item === id && r[type] === k) ? 'checked' : ''}>` : ''}${esc(n)}</label>${glyph(type + k, 'edit', '编辑') + glyph('remove' + type + k, 'bin', '删除')}</div>`,
        )
        .join('')
  }
  show(html + '<div id="edit"></div>', id ? '整理文献' : '管理分类')
  async function change(data) {
    await api('category', data)
    lib = await api('library')
    categories(id)
    renderFilters()
    renderItems()
  }
  for (let type of ['folder', 'tag']) {
    for (let r of [...lib[type + 's'], { id: null, name: '' }]) {
      bind(type + (r.id || 'new'), () => {
        $('#edit').innerHTML =
          '<div class="row inset">' +
          field('name', '名称') +
          (type === 'folder'
            ? '<select id="parent">' + options([['', '根目录'], ...names()], r.parent) + '</select>'
            : '') +
          btn('save', '保存', 'primary') +
          '</div>'
        $('#name').value = r.name
        $('#name').focus()
        bind('save', () =>
          change({
            type,
            id: r.id,
            name: val('name'),
            parent: Number($('#parent')?.value) || null,
          }),
        )
      })
      bind(
        'remove' + type + r.id,
        () =>
          confirm('删除此分类？子文件夹将移至根目录。') && change({ type, id: r.id, remove: true }),
      )
    }
  }
  all('[data-link]').forEach(
    (e) =>
      (e.onchange = () =>
        change({ item: id, type: e.dataset.link, id: +e.value, remove: !e.checked })),
  )
}
async function importDialog() {
  show(
    `<label>arXiv 编号或论文链接</label><div class="row">${field('source', '例如 2512.24601v3')}${btn('import', '导入', 'primary')}</div>
 <small>支持 arXiv 和获准站点的 PDF 直链。</small>
 <div id="uploadArea">${btn('local', '选择或拖入 PDF', 'secondary', 'upload')}<small>仅自己可见 · 最大 32 MB</small><input type="file" id="upload" accept="application/pdf" hidden></div>
 <div id="busy" role="status"></div><div id="imports"></div>`,
    '导入文献',
  )
  async function bring(path, data) {
    let status = $('#busy'),
      controls = [$('#local'), $('#import')]
    controls.forEach((b) => (b.disabled = true))
    status.textContent =
      path === 'import' ? '正在获取论文，首个可用格式将自动打开…' : '正在校验并保存 PDF…'
    try {
      let id = await api(path, data)
      lib = await api('library')
      if (status.isConnected) await read(id)
      else if ($('#items')) renderItems()
    } catch (e) {
      status.textContent = e.message
    } finally {
      controls.forEach((b) => (b.disabled = false))
    }
  }
  $('#source').focus()
  $('#source').onkeydown = (e) => {
    if (e.key === 'Enter') $('#import').click()
  }
  bind('import', () => bring('import', { input: val('source') }))
  bind('local', () => $('#upload').click())
  const area = $('#uploadArea')
  area.ondragover = (e) => {
    e.preventDefault()
    area.classList.add('hover')
  }
  area.ondragleave = () => area.classList.remove('hover')
  area.ondrop = (e) => {
    e.preventDefault()
    area.classList.remove('hover')
    if (!$('#local').disabled) upload(e.dataTransfer.files[0])
  }
  $('#upload').onchange = (e) => upload(e.target.files[0])
  function upload(file) {
    if (!file) return
    if (file.size > 33554432 || !file.name.toLowerCase().endsWith('.pdf'))
      return notify('请选择 32 MB 以内的 PDF 文件')
    let f = new FormData()
    f.append('file', file)
    bring('upload', f)
  }
  let log = $('#imports')
  let rows = await api('imports')
  if (rows.length)
    log.innerHTML =
      '<details><summary>近期导入</summary>' +
      rows
        .slice(0, 10)
        .map(
          (i) =>
            `<div class="entry row between"><span>${esc(i.input)}</span><small>${{ DONE: '已导入', FAILED: '失败', RUNNING: i.paper ? '可阅读 · 后台下载中' : '进行中', PARTIAL: '可阅读 · 部分格式未取得' }[i.status] || esc(i.status)}</small></div>`,
        )
        .join('') +
      '</details>'
}
let searchTimer,
  searchSequence = 0,
  discover = false
async function library(onlyRecent = false) {
  recent = onlyRecent
  discover = false
  lib = await api('library')
  page(
    `<div class="catalog"><div class="toolbar"><h1>${recent ? '最近阅读' : '文献库'} <small id="count"></small></h1>
     ${btn('bring', '导入文献', 'primary', 'add')}</div>
     <div class="command"><div class="search">${icon('search')}${field('search', '搜索论文、作者、编号或期刊', 'search')}<kbd>/</kbd></div>
     ${recent ? '' : btn('discover', '发现文献', 'subtle', 'compass')}
     <label class="sort">${icon('sort')}<select id="sortOrder" aria-label="排序">${options([
       ['opened', '最近阅读'],
       ['new', '最新添加'],
       ['title', '标题顺序'],
     ])}</select></label>
     <div class="switch">${glyph('list', 'list', '列表视图') + glyph('grid', 'grid', '卡片视图')}</div></div>
     <div id="batch" hidden></div><div id="items"></div></div>`,
    recent ? 'recent' : 'library',
  )
  bind('bring', importDialog)
  $('#search').oninput = () => {
    clearTimeout(searchTimer)
    searchSequence++
    searchTimer = setTimeout(renderItems, 200)
  }
  bind('discover', () => {
    discover = !discover
    $('#discover').classList.toggle('active', discover)
    $('#discover span').textContent = discover ? '返回已添加' : '发现文献'
    renderItems()
  })
  $('#sortOrder').onchange = renderItems
  for (const mode of ['list', 'grid']) bind(mode, () => view(mode))
  function view(mode) {
    $('#items').classList.toggle('cards', mode === 'grid')
    for (const key of ['list', 'grid']) $('#' + key).classList.toggle('active', mode === key)
    localStorage.setItem('layout', mode)
  }
  view(localStorage.getItem('layout') === 'grid' ? 'grid' : 'list')
  renderFilters()
  renderItems()
}
function renderFilters() {
  let f = $('#folder')?.value,
    t = $('#tag')?.value
  $('#filters').innerHTML =
    `<div class="row between"><small>分类</small>${glyph('organize', 'settings', '管理文件夹和标签')}</div>
  <label>${icon('folder')}<select aria-label="文件夹" id="folder">${options([[0, '所有文件夹'], ...names()], f)}</select></label>
  <label>${icon('tag')}<select aria-label="标签" id="tag">${options([[0, '所有标签'], ...lib.tags.map((t) => [t.id, t.name])], t)}</select></label>
  <div class="shortcuts">${names()
    .slice(0, 8)
    .map(([id, label]) => btn('filter' + id, label, 'subtle', 'folder'))
    .join('')}</div>`
  for (const id of ['folder', 'tag']) $('#' + id).onchange = renderItems
  for (const f of lib.folders)
    bind('filter' + f.id, () => {
      $('#folder').value = f.id
      renderItems()
    })
  bind('organize', () => categories())
}
function batch() {
  const picked = all('.pick:checked').map((e) => +e.value)
  $('#batch').hidden = !picked.length
  $('#batch').innerHTML =
    `<b>已选 ${picked.length} 篇</b>${btn('compare', picked.length > 1 ? '对比分析' : '分析论文', 'link', 'chat') + btn('recommend', '推荐下一篇', 'link') + glyph('unselect', 'close', '取消选择')}`
  bind('unselect', () => {
    all('.pick').forEach((e) => (e.checked = false))
    batch()
  })
  bind('compare', () => chat(null, picked, 'ANALYZE'))
  bind('recommend', () => chat(null, picked, 'RECOMMEND'))
}
const rowKey = (i) => i.id || 'paper' + i.paper
function entry(i) {
  const key = rowKey(i)
  const tags = lib.tagsOf
    .filter((t) => t.item === i.id)
    .map((t) => `<span class="badge">${esc(lib.tags.find((x) => x.id === t.tag)?.name)}</span>`)
    .join('')
  const menu =
    (i.id
      ? btn('sort' + key, '整理文献', 'subtle', 'folder') +
        btn('drop' + key, '移出文献库', 'danger', 'bin')
      : '') + (i.paper && user.admin ? btn('admin' + key, '管理资源', 'subtle', 'settings') : '')
  const authors = (i.authors || '').split(' · ')
  const byline =
    authors.slice(0, 2).join(' · ') + (authors.length > 2 ? ' 等 ' + authors.length + ' 人' : '')
  const source = [i.arxiv ? 'arXiv ' + i.arxiv : i.doi || 'PDF', i.venue]
    .filter(Boolean)
    .join('   ·   ')
  return `<div class="paper-row">
    ${i.id ? `<input type="checkbox" class="pick" aria-label="选择 ${esc(i.title)}" value="${i.id}" ${i.active === false ? 'disabled' : ''}>` : '<span></span>'}
    <div class="row-title">${icon('file')}<div>${btn('open' + key, (i.active === false ? '[已下架] ' : '') + i.title, 'title')}
    <div class="origin">${esc(source)}</div></div></div>
    <span class="authors" title="${esc(i.authors)}">${esc(byline || '—')}</span>
    <div class="tags">${tags || '—'}</div>
    ${i.id ? `<time title="${esc(i.opened)}">${esc(i.opened?.slice(0, 10) || '未读')}</time>` : btn('join' + key, '添加', 'link', 'add')}
    ${menu ? `<details class="popup"><summary aria-label="更多操作" title="更多操作">${icon('more')}</summary><div>${menu}</div></details>` : '<span></span>'}</div>`
}
async function renderItems() {
  const target = $('#items')
  if (!target) return
  const seq = ++searchSequence,
    query = val('search'),
    folder = +($('#folder')?.value || 0),
    tag = +($('#tag')?.value || 0)
  const result =
    query || discover ? await api('library?' + new URLSearchParams({ query, discover })) : lib
  if (seq !== searchSequence || !target.isConnected) return
  let rows = result.items.filter(
    (i) =>
      (!recent || i.opened) &&
      (!folder || lib.foldersOf.some((x) => x.item === i.id && x.folder === folder)) &&
      (!tag || lib.tagsOf.some((x) => x.item === i.id && x.tag === tag)),
  )
  if (val('sortOrder') === 'title') rows.sort((a, b) => a.title.localeCompare(b.title))
  if (val('sortOrder') === 'new') rows.sort((a, b) => (b.id || 0) - (a.id || 0))
  $('#count').textContent = rows.length
  target.innerHTML =
    `<div class="paper-row headings"><span></span><span>论文标题</span><span class="authors">作者</span><span class="tags">标签</span><time>最近阅读</time></div>` +
    rows.map(entry).join('') +
    (rows.length
      ? ''
      : `<div class="empty">${icon('library')}<h2>${folder || tag || query ? '没有匹配的文献' : recent ? '还没有阅读记录' : '添加第一篇论文'}</h2>
    ${recent ? btn('browse', '打开文献库', 'link') : btn('newPaper', '导入链接或 PDF', 'link', 'add')}</div>`)
  bind('browse', () => library())
  bind('newPaper', importDialog)
  all('.pick').forEach((e) => (e.onchange = batch))
  batch()
  for (const i of rows) {
    const key = rowKey(i)
    async function join() {
      if (i.id) return i.id
      let id = await api('join/' + i.paper, {})
      lib = await api('library')
      return id
    }
    bind('open' + key, async () => read(await join()))
    bind('join' + key, async () => {
      await join()
      renderItems()
      notify('已添加到文献库')
    })
    bind('sort' + key, () => categories(i.id))
    bind('admin' + key, () => admin({ ...i, id: i.paper }))
    bind('drop' + key, async () => {
      const message = i.personal
        ? '将永久删除上传的 PDF 文件及阅读记录，保留聊天。确定删除？'
        : '移出此文献并删除个人阅读记录？聊天将保留。'
      if (!confirm(message)) return
      await del('items/' + i.id)
      if (lastItem === i.id) lastItem = null
      lib = await api('library')
      renderItems()
    })
  }
}
function admin(i) {
  show(
    `<p>${esc(i.title)}</p><label>操作原因${field('reason', '记录在审计日志中')}</label>
 <div class="row entry">${field('newTitle', '新标题') + btn('EDIT', '修改标题')}</div>
 ${i.arxiv ? '<div class="row entry"><input type="file" accept="application/pdf" id="replacement">' + btn('REPLACE', '替换同版本 PDF') + '</div>' : ''}
 <div class="row between inset">${btn(i.active ? 'DISABLE' : 'ENABLE', i.active ? '下架' : '上架') + btn('DELETE', '预览永久删除', 'danger', 'bin')}</div><div id="impact"></div>`,
    '管理共享资源',
  )
  for (let action of ['EDIT', 'DISABLE', 'ENABLE', 'REPLACE', 'DELETE'])
    bind(action, async () => {
      let form = new FormData()
      form.set('action', action)
      form.set('reason', val('reason'))
      form.set('title', val('newTitle'))
      if (!val('reason')) throw Error('请先填写操作原因')
      if (action === 'REPLACE') {
        if (!$('#replacement').files.length) throw Error('请选择 PDF')
        form.set('file', $('#replacement').files[0])
      }
      async function submit() {
        await api('admin/' + i.id, form)
        dialog.close()
        lib = await api('library')
        renderItems()
      }
      if (action === 'DELETE') {
        let { token, impact: x } = await api('admin/' + i.id + '/preview', {})
        form.set('token', token)
        $('#impact').innerHTML =
          `<p>将永久删除 ${x.items} 个个人条目、${x.assets} 份资源及 ${x.enhancements} 条阅读数据。${x.references} 条引用或授权失效，清理 ${x.runFiles} 份运行文件。聊天主体和审计记录保留。</p>${btn('confirmDelete', '确认永久删除', 'danger')}`
        bind('confirmDelete', submit)
      } else await submit()
    })
}
