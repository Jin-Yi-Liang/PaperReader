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
function categories(id, type) {
  let html = ''
  const folder = type === 'folder'
  let rows = type === 'folder' ? names() : lib.tags.map((x) => [x.id, x.name])
  html +=
    `<div class="row between"><h3>${type === 'folder' ? '文件夹' : '标签'}</h3>${btn(type + 'new', '新建', 'subtle', 'add')}</div>` +
    rows
      .map(
        ([k, n]) =>
          `<div class="row entry"><label class="grow">${id ? `<input type="checkbox" data-link="${type}" value="${k}" ${lib[type + 'sOf'].some((r) => r.item === id && r[type] === k) ? 'checked' : ''}>` : ''}${esc(n)}</label>${glyph(type + k, 'edit', '编辑') + glyph('remove' + type + k, 'bin', '删除')}</div>`,
      )
      .join('')
  show('<div id="edit"></div>' + html, folder ? (id ? '整理到文件夹' : '管理文件夹') : '添加标签')
  async function change(data) {
    await api('category', data)
    lib = await api('library')
    categories(id, type)
    renderFilters()
    renderItems()
  }
  const entries = folder ? lib.folders : [...lib.tags, { id: null, name: '' }]
  if (folder) bind('foldernew', () => createFolder())
  for (const r of entries) {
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
          item: !folder && !r.id ? id : null,
          name: val('name'),
          parent: Number($('#parent')?.value) || null,
        }),
      )
    })
    bind(
      'remove' + type + r.id,
      () =>
        confirm(
          folder
            ? '删除此文件夹？子文件夹将移至根目录。'
            : '删除此标签？所有关联文献都将移除此标签。',
        ) && change({ type, id: r.id, remove: true }),
    )
  }
  all('[data-link]').forEach(
    (e) =>
      (e.onchange = () =>
        change({ item: id, type: e.dataset.link, id: +e.value, remove: !e.checked })),
  )
}
function createFolder(parent = null) {
  show(
    `<form id="createFolder" class="stack">
    <label>文件夹名称${field('folderName', '输入文件夹名称')}</label>
    <div class="actions">${btn('saveFolder', '创建', 'primary')}</div>
  </form>`,
    parent === null ? '新建文件夹' : '新建子文件夹',
  )
  $('#folderName').focus()
  $('#createFolder').onsubmit = async (e) => {
    e.preventDefault()
    const submit = $('#saveFolder')
    submit.disabled = true
    try {
      await api('category', {
        type: 'folder',
        name: val('folderName'),
        parent,
      })
      lib = await api('library')
      const parents = new Map(lib.folders.map((f) => [f.id, f.parent]))
      for (let id = parent; id; id = parents.get(id)) collapsedFolders.delete(id)
      if (submit.isConnected) dialog.close()
      renderFolderNav()
    } finally {
      submit.disabled = false
    }
  }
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
  if (!log?.isConnected) return
  // History is keyed by import, while only a surviving personal item can be opened.
  const available = new Map(
    lib.items.filter((i) => i.paper && i.active !== false).map((i) => [i.paper, i.id]),
  )
  const history = rows.slice(0, 10).map((i) => ({ ...i, item: available.get(i.paper) }))
  if (history.length)
    log.innerHTML =
      '<details><summary>近期导入</summary>' +
      history
        .map(
          (i) =>
            `<div class="entry row between"><span>${esc(i.input)}</span><small>${{ DONE: '已导入', FAILED: '失败', RUNNING: i.paper ? '可阅读 · 后台下载中' : '进行中', PARTIAL: '可阅读 · 部分格式未取得' }[i.status] || esc(i.status)}</small>${i.item ? btn('openImport' + i.id, '打开', 'link') : ''}</div>`,
        )
        .join('') +
      '</details>'
  for (const row of history) if (row.item) bind('openImport' + row.id, () => read(row.item))
}
let searchTimer,
  searchSequence = 0,
  discover = false
// Zero is a virtual view. Positive IDs are user folders, null opens all saved items from settings.
const RECENT = 0
let currentFolder = RECENT
async function library(folder = currentFolder) {
  currentFolder = folder
  discover = false
  lib = await api('library')
  page(
    `<div class="catalog"><div class="toolbar catalog-toolbar"><div>
     <div class="row"><h1 id="catalogTitle" hidden></h1><small id="count" aria-live="polite"></small></div></div>
     <div class="row">
     ${glyph('toggleLibrarySearch', 'search', '搜索文献')}
     <details id="filterMenu" class="popup">
       <summary class="secondary" style="display:flex;width:auto;padding:0 10px;gap:5px" aria-label="筛选">${icon('settings')}<span id="filterLabel">筛选</span></summary>
       <div id="libraryFilters" aria-label="按标签筛选"></div></details>
     <details id="libraryMore" class="popup">
       <summary class="secondary" title="更多选项" aria-label="更多选项">${icon('more')}</summary>
       <div style="min-width:164px">
       ${btn('manageFolders', '管理文件夹', 'subtle', 'folder')}
       ${btn('discover', '发现文献', 'subtle', 'compass')}
       <label class="sort" style="padding-inline:6px">${icon('sort')}<select id="sortOrder" aria-label="排序">${options(
         [
           ['opened', '最近阅读'],
           ['new', '最新添加'],
           ['title', '标题顺序'],
         ],
       )}</select></label>
       <div class="row">
       ${btn('list', '列表', 'subtle', 'list') + btn('grid', '卡片', 'subtle', 'grid')}
       </div>
       </div></details>
       ${btn('bring', '导入文献', 'primary', 'add')}</div>
     <div id="catalogSearchBar" role="search" aria-label="搜索文献" hidden><div class="search">${icon('search')}${field('search', '搜索论文、作者、编号或期刊', 'search')}<kbd>/</kbd></div></div></div>
     <section>
     <div id="batch" hidden></div><div id="items"></div></section></div>`,
    'library',
  )
  bind('manageFolders', () => {
    $('#libraryMore').open = false
    categories(null, 'folder')
  })
  bind('bring', importDialog)
  const searchBar = $('#catalogSearchBar')
  function setSearch(showSearch) {
    searchBar.hidden = !showSearch
    $('#toggleLibrarySearch').setAttribute('aria-expanded', String(showSearch))
    if (showSearch) $('#search').focus()
    else if ($('#search').value) {
      $('#search').value = ''
      renderItems()
    }
  }
  $('#toggleLibrarySearch').setAttribute('aria-controls', 'catalogSearchBar')
  $('#toggleLibrarySearch').setAttribute('aria-expanded', 'false')
  bind('toggleLibrarySearch', () => setSearch(searchBar.hidden))
  $('#search').onkeydown = (event) => {
    if (event.key === 'Escape') {
      setSearch(false)
      $('#toggleLibrarySearch').focus()
    }
  }
  for (const id of ['filterMenu', 'libraryMore']) {
    const menu = $('#' + id)
    if (!menu) continue
    const panel = menu.querySelector(':scope > div')
    panel.hidden = !menu.open
    menu.addEventListener('toggle', () => {
      panel.hidden = !menu.open
    })
  }
  $('#search').oninput = () => {
    clearTimeout(searchTimer)
    searchSequence++
    searchTimer = setTimeout(renderItems, 200)
  }
  bind('discover', () => {
    discover = !discover
    $('#discover').classList.toggle('active', discover)
    $('#discover span').textContent = discover ? '返回我的文献' : '发现文献'
    if (discover) all('#libraryFilters input').forEach((e) => (e.checked = false))
    $('#filterMenu').hidden = discover
    $('#libraryMore').open = false
    renderFilters()
    renderItems()
  })
  $('#sortOrder').onchange = () => {
    $('#libraryMore').open = false
    renderItems()
  }
  for (const mode of ['list', 'grid'])
    bind(mode, () => {
      view(mode)
      $('#libraryMore').open = false
    })
  function view(mode) {
    $('#items').classList.toggle('cards', mode === 'grid')
    for (const key of ['list', 'grid']) $('#' + key).classList.toggle('active', mode === key)
    localStorage.setItem('layout', mode)
  }
  view(localStorage.getItem('layout') === 'grid' ? 'grid' : 'list')
  renderFilters()
  renderItems()
}
const folderSegmenter =
  typeof Intl.Segmenter === 'function'
    ? new Intl.Segmenter(undefined, { granularity: 'grapheme' })
    : null
function folderMark(label) {
  const text = label.trim()
  const chars = folderSegmenter
    ? Array.from(folderSegmenter.segment(text), (part) => part.segment)
    : Array.from(text)
  return chars.slice(0, 2).join('')
}
const collapsedFolders = new Set()
function folderTree(rows) {
  const children = new Map()
  for (const f of lib.folders) {
    const parent = f.parent || RECENT
    if (!children.has(parent)) children.set(parent, [])
    children.get(parent).push(f)
  }
  const paths = new Map(rows)
  function link(id, label) {
    const active = !discover && main.dataset.page === 'library' && id === currentFolder
    const mark = id === RECENT ? icon('recent') : esc(folderMark(label))
    return `<button class="nav-link ${active ? 'active' : ''}" data-folder="${id}" title="${esc(paths.get(id))}" aria-label="${esc(paths.get(id))}">
      <span aria-hidden="true" class="folder-mark ${id === RECENT ? '' : 'folder-initials'}">${mark}</span><span class="folder-label">${esc(label)}</span></button>`
  }
  function branch(parent) {
    return (children.get(parent) || [])
      .map(({ id, name }) => {
        const open = !collapsedFolders.has(id)
        const toggle = children.has(id)
          ? `<button class="tree-toggle" aria-expanded="${open}" aria-controls="children${id}" aria-label="${open ? '收起' : '展开'} ${esc(name)}">${icon('next')}</button>`
          : ''
        return `<div class="tree-node"><div class="tree-row">${toggle}${link(id, name)}
          <button type="button" class="icon child-folder-add" data-new-child="${id}" title="新建子文件夹" aria-label="在 ${esc(name)} 下新建子文件夹">${icon('add')}</button></div>
        ${toggle ? `<div class="tree-children" id="children${id}" ${open ? '' : 'hidden'}>${branch(id)}</div>` : ''}</div>`
      })
      .join('')
  }
  return (
    link(RECENT, '最近阅读') +
    `<div class="folder-head"><span>文件夹</span>${glyph('newFolder', 'add', '新建文件夹')}</div>` +
    branch(RECENT)
  )
}
function renderFolderNav() {
  if (!lib) return
  const nav = $('#workspace')
  const rows = [[RECENT, '最近阅读'], ...names()]
  if (currentFolder !== null && !rows.some(([id]) => id === currentFolder)) currentFolder = RECENT
  nav.innerHTML = folderTree(rows)
  bind('newFolder', () => createFolder())
  nav.querySelectorAll('[data-new-child]').forEach((button) => {
    button.onclick = () => createFolder(Number(button.dataset.newChild))
  })
  nav.querySelectorAll('.tree-toggle').forEach((toggle) => {
    toggle.onclick = () => {
      const row = toggle.closest('.tree-row')
      const id = +row.querySelector('[data-folder]').dataset.folder
      const branch = toggle.closest('.tree-node').querySelector('.tree-children')
      branch.hidden = !branch.hidden
      if (branch.hidden) collapsedFolders.add(id)
      else collapsedFolders.delete(id)
      toggle.setAttribute('aria-expanded', String(!branch.hidden))
      toggle.setAttribute(
        'aria-label',
        (branch.hidden ? '展开 ' : '收起 ') + row.querySelector('.folder-label').textContent,
      )
    }
  })
  nav.querySelectorAll('[data-folder]').forEach((button) => {
    const id = Number(button.dataset.folder)
    button.setAttribute('aria-current', button.classList.contains('active') ? 'true' : 'false')
    button.onclick = async () => {
      currentFolder = id
      document.body.classList.remove('drawer')
      syncSidebarButton()
      if (discover || main.dataset.page !== 'library') await library()
      else {
        renderFolderNav()
        document.querySelector(`[data-folder="${id}"]`).focus()
        renderItems()
      }
    }
  })
  const heading = $('#catalogTitle')
  if (heading) {
    heading.textContent = discover
      ? '共享文献'
      : rows.find(([id]) => id === currentFolder)?.[1] || '文献库'
    heading.hidden = !heading.textContent
  }
}
function renderFilters() {
  const pane = $('#libraryFilters')
  if (!pane) return
  renderFolderNav()
  const selected = selectedTags()
  pane.innerHTML = `<div class="row between"><small>标签</small>${btn('resetFilters', '清除筛选', 'link')}</div>
    ${lib.tags.map((t) => `<label><input type="checkbox" value="${t.id}" ${selected.includes(t.id) ? 'checked' : ''}>${esc(t.name)}</label>`).join('') || '<small>在论文的「…」菜单中添加标签</small>'}`
  function refreshFilterBadge() {
    const count = selectedTags().length
    $('#resetFilters').hidden = !count
    $('#filterLabel').textContent = count ? '筛选 · ' + count : '筛选'
  }
  pane.onchange = () => {
    refreshFilterBadge()
    renderItems(true)
  }
  bind('resetFilters', () => {
    all('#libraryFilters input').forEach((e) => (e.checked = false))
    pane.onchange()
  })
  refreshFilterBadge()
}
function selectedTags() {
  return all('#libraryFilters input:checked').map((e) => +e.value)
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
      ? btn('tags' + key, '添加标签', 'subtle', 'tag') +
        btn('sort' + key, '整理到文件夹', 'subtle', 'folder') +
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
async function renderItems(refresh = false) {
  const target = $('#items')
  if (!target) return
  const seq = ++searchSequence,
    query = val('search'),
    folder = discover ? null : currentFolder,
    tags = selectedTags()
  const params = new URLSearchParams({ query, discover })
  for (const tag of tags) params.append('tag', tag)
  const result = refresh || tags.length || query || discover ? await api('library?' + params) : lib
  if (seq !== searchSequence || !target.isConnected) return
  const recent = folder === RECENT
  const rows = result.items.filter((i) => {
    if (discover && !i.paper) return false
    if (recent && !i.opened) return false
    if (folder && !lib.foldersOf.some((x) => x.item === i.id && x.folder === folder)) return false
    return true
  })
  const sort = $('#sortOrder')
  if (sort) {
    sort.disabled = recent
    if (recent) sort.value = 'opened'
  }
  // The API already orders by opened with full database precision.
  if (val('sortOrder') === 'title') rows.sort((a, b) => a.title.localeCompare(b.title))
  else if (val('sortOrder') === 'new') rows.sort((a, b) => (b.id || 0) - (a.id || 0))
  $('#count').textContent = rows.length + ' 篇'
  target.innerHTML =
    `<div class="paper-row headings"><span></span><span>论文标题</span><span class="authors">作者</span><span class="tags">标签</span><time>最近阅读</time></div>` +
    rows.map(entry).join('') +
    (rows.length
      ? ''
      : `<div class="empty">${icon('library')}<h2>${recent && !query && !tags.length ? '还没有阅读记录' : folder !== null || discover || tags.length || query ? '没有匹配的文献' : '添加第一篇论文'}</h2>
    ${folder !== null || discover || tags.length || query ? '' : btn('newPaper', '导入链接或 PDF', 'link', 'add')}</div>`)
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
    bind('tags' + key, () => categories(i.id, 'tag'))
    bind('sort' + key, () => categories(i.id, 'folder'))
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
