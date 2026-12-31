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
  const folder = type === 'folder'
  const rows = folder ? names() : lib.tags.map((x) => [x.id, x.name])
  const linked = new Set(lib[type + 'sOf'].filter((r) => r.item === id).map((r) => r[type]))
  const html = rows.map(([key, name]) =>
    `<div class="entry category-row">
      <label><input type="checkbox" data-link="${type}" value="${key}" ${linked.has(key) ? 'checked' : ''}>
        <span title="${esc(name)}">${esc(name)}</span></label>
      ${folder ? '' : glyph('tag' + key, 'edit', '编辑 ' + name) + glyph('removetag' + key, 'bin', '删除 ' + name)}
    </div>`
  ).join('')
  show(`<div class="row between category-head"><small>勾选后自动保存</small>
    ${btn(type + 'new', folder ? '新建文件夹' : '新建标签', 'subtle', 'add')}</div>
    <div id="edit"></div>${html}`, folder ? '整理到文件夹' : '添加标签')
  async function change(data) {
    await api('category', data)
    lib = await api('library')
    categories(id, type)
    renderFilters()
    renderItems()
  }
  const entries = folder ? [] : [...lib.tags, { id: null, name: '' }]
  if (folder) bind('foldernew', () => createFolder(null, () => categories(id, type)))
  for (const r of entries) {
    bind(type + (r.id || 'new'), () => {
      $('#edit').innerHTML =
        '<div class="row inset">' +
        field('name', '名称') +
        btn('save', '保存', 'primary') +
        '</div>'
      $('#name').value = r.name
      $('#name').focus()
      bind('save', () =>
        change({
          type,
          id: r.id,
          item: !r.id ? id : null,
          name: val('name'),
        }),
      )
    })
    bind(
      'remove' + type + r.id,
      () => confirm('删除此标签？所有关联文献都将移除此标签。') && change({ type, id: r.id, remove: true }),
    )
  }
  all('[data-link]').forEach(
    (e) =>
      (e.onchange = () =>
        change({ item: id, type: e.dataset.link, id: +e.value, remove: !e.checked })),
  )
}
function createFolder(parent = null, onCreated) {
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
      if (submit.isConnected) {
        if (onCreated) onCreated()
        else dialog.close()
      }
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
const TRASH = -1
const sortOptions = [
  ['opened', '最近阅读'], ['openedAsc', '最早阅读'],
  ['new', '最新添加'], ['old', '最早添加'],
  ['title', '标题正序'], ['titleDesc', '标题倒序'],
]
let allTagMatches = false
let currentFolder = RECENT
function bindSortMenu() {
  const sortMenu = $('#sortMenu')
  const sortButtons = all('#sortMenu button')
  function selectSort(button) {
    $('#sortLabel').textContent = button.textContent
    sortMenu.querySelector('summary').setAttribute('aria-label', '排序，' + button.textContent)
    for (const option of sortButtons) option.setAttribute('aria-pressed', String(option === button))
  }
  selectSort(sortButtons[0])
  for (const button of sortButtons) {
    button.onclick = () => {
      if (button.getAttribute('aria-pressed') !== 'true') {
        selectSort(button)
        renderItems()
      }
      sortMenu.open = false
      sortMenu.querySelector('summary').focus()
    }
  }
}

async function library(folder = currentFolder) {
  currentFolder = folder
  discover = false
  lib = await api('library')
  page(
    `<div class="catalog"><div class="catalog-toolbar">
     <div class="catalog-heading"><h1 id="catalogTitle" hidden></h1><small id="count" aria-live="polite"></small></div>
     <div class="catalog-controls" ${folder === TRASH ? 'hidden' : ''}>
     ${glyph('toggleLibrarySearch', 'search', '搜索文献（快捷键 /）')}
     <details id="filterMenu" class="popup">
       <summary class="secondary" aria-label="筛选">${icon('settings')}<span id="filterLabel">筛选</span></summary>
       <div id="libraryFilters" aria-label="按标签筛选"></div></details>
     ${btn('discover', '发现文献', 'secondary', 'compass')}
     <details id="sortMenu" class="popup">
       <summary class="secondary" title="排序">${icon('sort')}<span id="sortLabel"></span>${icon('next')}</summary>
       <div><div class="segment" role="group" aria-label="排序方式">
         ${sortOptions.map(([value, label]) =>
           `<button type="button" class="subtle" value="${value}">${label}</button>`
         ).join('')}
       </div></div>
     </details>
     <details id="displayMenu" class="popup"><summary class="secondary">${icon('list')}<span>显示</span></summary>
       <div><div class="segment" role="group" aria-label="显示方式">
       ${btn('list', '条目', 'subtle', 'list') + btn('grid', '卡片', 'subtle', 'grid')}</div></div>
     </details>
     ${btn('bring', '导入文献', 'primary', 'add')}</div>
     <div id="catalogSearchBar" role="search" aria-label="搜索文献" hidden><div class="search">${icon('search')}${field('search', '搜索论文、作者、编号或期刊', 'search')}</div></div></div>
     <section>
     <div id="batch" hidden></div><div id="items"></div></section></div>`,
    'library',
  )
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
  for (const id of ['filterMenu', 'sortMenu', 'displayMenu']) {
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
    $('#discover').setAttribute('aria-label', $('#discover span').textContent)
    $('#discover').title = $('#discover span').textContent
    if (discover) all('#libraryFilters input').forEach((e) => (e.checked = false))
    $('#filterMenu').hidden = discover
    renderFilters()
    renderItems()
  })
  bindSortMenu()
  for (const mode of ['list', 'grid'])
    bind(mode, () => {
      view(mode)
      $('#displayMenu').open = false
    })
  function view(mode) {
    $('#items').classList.toggle('cards', mode === 'grid')
    for (const key of ['list', 'grid']) {
      $('#' + key).classList.toggle('active', mode === key)
      $('#' + key).setAttribute('aria-pressed', String(mode === key))
    }
    localStorage.setItem('layout', mode)
  }
  $('#discover').title = '发现文献'
  if (folder !== TRASH) view(localStorage.getItem('layout') === 'grid' ? 'grid' : 'list')
  renderFilters()
  await renderItems()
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
    const mark = id === RECENT ? icon('recent') : id === TRASH ? icon('bin') : esc(folderMark(label))
    return `<button class="nav-link ${active ? 'active' : ''}" data-folder="${id}" ${id > 0 ? 'draggable="true"' : ''} title="${esc(paths.get(id))}" aria-label="${esc(paths.get(id))}">
      <span aria-hidden="true" class="folder-mark ${id === RECENT ? '' : 'folder-initials'}">${mark}</span><span class="folder-label">${esc(label)}</span></button>`
  }
  function branch(parent, depth = 0) {
    return (children.get(parent) || [])
      .map(({ id, name }) => {
        const open = !collapsedFolders.has(id)
        const toggle = children.has(id)
          ? `<button class="tree-toggle" aria-expanded="${open}" aria-controls="children${id}" aria-label="${open ? '收起' : '展开'} ${esc(name)}">${icon('next')}</button>`
          : ''
        return `<div class="tree-node"><div class="tree-row" style="--depth:${Math.min(depth, 4)}">${toggle}${link(id, name)}
          <div class="folder-actions"><button type="button" class="icon child-folder-add" data-new-child="${id}" title="新建子文件夹" aria-label="在 ${esc(name)} 下新建子文件夹">${icon('add')}</button>
          ${glyph('renameFolder' + id, 'edit', '重命名 ' + name)}
          ${glyph('deleteFolder' + id, 'bin', '删除 ' + name)}</div></div>
        ${toggle ? `<div class="tree-children" id="children${id}" ${open ? '' : 'hidden'}>${branch(id, depth + 1)}</div>` : ''}</div>`
      })
      .join('')
  }
  return (
    link(RECENT, '最近阅读') +
    `<div class="folder-head"><span>文件夹</span>${glyph('newFolder', 'add', '新建文件夹')}</div>` +
    branch(RECENT) + link(TRASH, '最近删除')
  )
}
function renderFolderNav() {
  if (!lib) return
  const nav = $('#workspace')
  const rows = [[RECENT, '最近阅读'], ...names(), [TRASH, '最近删除']]
  if (currentFolder !== null && !rows.some(([id]) => id === currentFolder)) currentFolder = RECENT
  const scrollTop = nav.scrollTop
  nav.innerHTML = folderTree(rows)
  nav.scrollTop = scrollTop
  bind('newFolder', () => createFolder())
  for (const folder of lib.folders) {
    bind('renameFolder' + folder.id, () => renameFolder(folder))
    bind('deleteFolder' + folder.id, () => removeFolder(folder))
  }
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
      const previous = currentFolder
      currentFolder = id
      document.body.classList.remove('drawer')
      syncSidebarButton()
      if (discover || main.dataset.page !== 'library' || id === TRASH || previous === TRASH) await library(id)
      else {
        renderFolderNav()
        document.querySelector(`[data-folder="${id}"]`)?.focus()
        renderItems()
      }
    }
    if (id > 0) folderDropTarget(button, id)
  })
  const heading = $('#catalogTitle')
  if (heading) {
    heading.textContent = discover
      ? '共享文献'
      : rows.find(([id]) => id === currentFolder)?.[1] || '文献库'
    heading.title = heading.textContent
    heading.hidden = !heading.textContent
  }
}
async function refreshLibrary() {
  lib = await api('library')
  syncMaterials()
  renderFilters()
  await renderItems()
}

function renameFolder(folder) {
  show(`<form id="renameFolderForm" class="stack"><label>文件夹名称
    <input id="renameFolderName" value="${esc(folder.name)}" maxlength="150" required></label>
    <label>上级文件夹${selectField('renameFolderParent', '上级文件夹',
      [['', '根目录'], ...names().filter(([id]) => id !== folder.id)], folder.parent ?? '')}</label>
    <div class="actions"><button class="primary">保存</button></div></form>`, '编辑文件夹')
  $('#renameFolderForm').onsubmit = async (event) => {
    event.preventDefault()
    await api('category', { type: 'folder', id: folder.id, name: val('renameFolderName'), parent: Number(val('renameFolderParent')) || null })
    dialog.close()
    await refreshLibrary()
  }
}

async function removeFolder(folder) {
  const impact = await api(`category/folders/${folder.id}/impact`)
  show(`<p>「${esc(folder.name)}」含 ${impact.folders - 1} 个子文件夹、${impact.items} 篇文献。</p>
    <p>仅移除这一层会保留文献，并将子文件夹提升一级。删除整个子树会把其中的文献移到最近删除，可在 30 天内恢复文献。${impact.shared ? ' 有 ' + impact.shared + ' 篇文献还属于其他文件夹，删除整个子树也会把这些文献移入最近删除。' : ''}</p>
    <div class="actions">${btn('liftFolder', '仅移除这一层', 'secondary')}
      ${btn('deleteFolderTree', '删除整个子树', 'danger')}</div>`, '删除文件夹')
  async function remove(tree) {
    await api(`category/folders/${folder.id}/remove`, { tree })
    collapsedFolders.delete(folder.id)
    dialog.close()
    await refreshLibrary()
  }
  bind('liftFolder', () => remove(false))
  bind('deleteFolderTree', () => remove(true))
}

const folderDragType = 'application/x-paperreader-folder'
const itemDragType = 'application/x-paperreader-items'
function folderDropTarget(button, id) {
  button.ondragstart = (event) => {
    event.dataTransfer.setData(folderDragType, String(id))
    event.dataTransfer.effectAllowed = 'move'
  }
  button.ondragover = (event) => {
    const types = [...event.dataTransfer.types]
    if (!types.includes(folderDragType) && !types.includes(itemDragType)) return
    event.preventDefault()
    event.dataTransfer.dropEffect = types.includes(folderDragType) ? 'move' : 'copy'
    button.classList.add('drop-target')
  }
  button.ondragleave = () => button.classList.remove('drop-target')
  button.ondrop = async (event) => {
    event.preventDefault()
    button.classList.remove('drop-target')
    const moving = Number(event.dataTransfer.getData(folderDragType))
    const picked = event.dataTransfer.getData(itemDragType)
    if (moving && moving !== id) {
      const folder = lib.folders.find((f) => f.id === moving)
      if (!folder) return
      await api('category', { type: 'folder', id: moving, name: folder.name, parent: id })
      collapsedFolders.delete(id)
      await refreshLibrary()
    } else if (picked) {
      await api('items/batch', { items: picked.split(',').map(Number), folder: id })
      await refreshLibrary()
      notify('已放入文件夹')
    }
  }
}

async function renderTrash(target, seq) {
  const rows = await api('items/trash')
  if (seq !== searchSequence || !target.isConnected) return
  $('#count').textContent = rows.length + ' 篇'
  $('#batch').hidden = true
  target.innerHTML = `<div class="trash-list"><div class="row between"><p>文献可在移入后的 30 天内恢复。</p>
    ${rows.length ? btn('emptyTrash', '清空最近删除', 'danger', 'bin') : ''}</div>
    ${rows.map((row) => {
      const title = mathTitle(row.title)
      return `<div class="trash-row"><div><strong>${title.html}</strong>
      <small>移入日期 ${esc(row.deleted_at?.slice(0, 10))}</small></div>
      ${btn('restoreItem' + row.id, '恢复', 'secondary')}
      ${glyph('forgetItem' + row.id, 'bin', '从最近删除中移除 ' + title.text)}</div>`
    }).join('')
      || '<p class="empty">最近删除为空</p>'}</div>`
  async function change(item, restore) {
    await api('items/trash', { item, restore })
    await refreshLibrary()
    notify(restore ? '已恢复到文献库' : '已从最近删除中移除')
  }
  function confirmRemoval(item) {
    show(`<p>${item ? '此文献' : '列表中的所有文献'}将无法从最近删除中恢复。</p>
      <div class="actions">${btn('confirmTrash', '确认', 'danger')}</div>`, '从最近删除中移除')
    bind('confirmTrash', async () => {
      await change(item, false)
      dialog.close()
    })
  }
  bind('emptyTrash', () => confirmRemoval(null))
  for (const row of rows) {
    bind('restoreItem' + row.id, () => change(row.id, true))
    bind('forgetItem' + row.id, () => confirmRemoval(row.id))
  }
}

function renderFilters() {
  const pane = $('#libraryFilters')
  if (!pane) return
  renderFolderNav()
  const selected = selectedTags()
  pane.innerHTML = `<div class="row between"><small>标签</small>${btn('resetFilters', '清除筛选', 'link')}</div>
    <div class="segment" role="group" aria-label="标签匹配方式">${btn('tagAny', '任一', 'subtle')}${btn('tagAll', '全部', 'subtle')}</div>
    ${lib.tags.map((t) => `<label><input type="checkbox" value="${t.id}" ${selected.includes(t.id) ? 'checked' : ''}><span title="${esc(t.name)}">${esc(t.name)}</span></label>`).join('') || '<small>在论文的「…」菜单中添加标签</small>'}`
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
  function matchAll(all) {
    allTagMatches = all
    $('#tagAny').setAttribute('aria-pressed', String(!all))
    $('#tagAll').setAttribute('aria-pressed', String(all))
  }
  bind('tagAny', () => { matchAll(false); renderItems() })
  bind('tagAll', () => { matchAll(true); renderItems() })
  matchAll(allTagMatches)
  refreshFilterBadge()
}
function selectedTags() {
  return all('#libraryFilters input:checked').map((e) => +e.value)
}
function batch() {
  const picked = all('.pick:checked').map((e) => +e.value)
  $('#batch').hidden = !picked.length
  $('#batch').innerHTML =
    `<b>已选 ${picked.length} 篇</b>${btn('filePicked', '放入文件夹', 'link', 'folder') + btn('trashPicked', '移到最近删除', 'link', 'bin') + btn('compare', picked.length > 1 ? '对比分析' : '分析论文', 'link', 'chat') + btn('recommend', '推荐下一篇', 'link') + glyph('unselect', 'close', '取消选择')}`
  bind('unselect', () => {
    all('.pick').forEach((e) => (e.checked = false))
    batch()
  })
  bind('filePicked', () => {
    const folders = names()
    show(folders.length ? `<label>目标文件夹${selectField('batchFolder', '目标文件夹', folders)}</label>
      <div class="actions">${btn('confirmFolderBatch', '放入文件夹', 'primary')}</div>`
      : `<p>先新建一个文件夹。</p><div class="actions">${btn('createBatchFolder', '新建文件夹', 'primary')}</div>`, '整理 ' + picked.length + ' 篇文献')
    bind('createBatchFolder', () => createFolder(null, () => $('#filePicked').click()))
    bind('confirmFolderBatch', async () => {
      await api('items/batch', { items: picked, folder: Number(val('batchFolder')) })
      dialog.close()
      await refreshLibrary()
    })
  })
  bind('trashPicked', () => confirmTrashItems(picked))
  bind('compare', () => chat(null, picked, 'ANALYZE'))
  bind('recommend', () => chat(null, picked, 'RECOMMEND'))
}
function confirmTrashItems(items) {
  show(`<p>将 ${items.length} 篇文献移到最近删除？30 天内可以恢复。</p>
    <div class="actions">${btn('confirmMoveTrash', '移到最近删除', 'danger')}</div>`, '移到最近删除')
  bind('confirmMoveTrash', async (event) => {
    const action = event.currentTarget
    action.disabled = true
    try {
      await api('items/batch', { items, trash: true })
      if (items.includes(lastItem)) lastItem = null
      dialog.close()
      await refreshLibrary()
      notify('已移到最近删除')
    } finally {
      action.disabled = false
    }
  })
}
const rowKey = (i) => i.id || 'paper' + i.paper
function entry(i) {
  const key = rowKey(i)
  const title = mathTitle(i.title)
  const prefix = i.active === false ? '[已下架] ' : ''
  const tags = lib.tagsOf
    .filter((t) => t.item === i.id)
    .map((t) => `<span class="badge">${esc(lib.tags.find((x) => x.id === t.tag)?.name)}</span>`)
    .join('')
  const menu =
    (i.id
      ? btn('tags' + key, '添加标签', 'subtle', 'tag') +
        btn('sort' + key, '整理到文件夹', 'subtle', 'folder') +
        btn('drop' + key, '移到最近删除', 'danger', 'bin')
      : '') + (i.paper && user.admin ? btn('admin' + key, '管理资源', 'subtle', 'settings') : '')
  const authors = (i.authors || '').split(' · ')
  const byline =
    authors.slice(0, 2).join(' · ') + (authors.length > 2 ? ' 等 ' + authors.length + ' 人' : '')
  const source = [i.arxiv ? 'arXiv ' + i.arxiv : i.doi || 'PDF', i.venue]
    .filter(Boolean)
    .join('   ·   ')
  return `<div class="paper-row">
    ${i.id ? `<input type="checkbox" class="pick" aria-label="选择 ${esc(title.text)}" value="${i.id}">` : '<span></span>'}
    <div class="row-title" title="${esc(title.text)}" ${i.id ? 'draggable="true" data-drag-item="' + i.id + '"' : ''}>${icon('file')}<div>
    <button id="open${key}" class="title" aria-label="${prefix}${esc(title.text)}"><span>${prefix}${title.html}</span></button>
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
  if (folder === TRASH) return renderTrash(target, seq)
  const params = new URLSearchParams({ query, discover, allTags: allTagMatches })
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
  const sort = $('#sortMenu [aria-pressed="true"]').value
  if (sort === 'title' || sort === 'titleDesc') {
    rows.sort((a, b) => (sort === 'title' ? 1 : -1) * a.title.localeCompare(b.title))
  } else if (sort === 'new' || sort === 'old') {
    rows.sort((a, b) => (sort === 'old' ? 1 : -1) * ((a.id || a.paper) - (b.id || b.paper)))
  } else if (sort === 'openedAsc') {
    rows.sort((a, b) => a.opened && b.opened ? a.opened.localeCompare(b.opened) : Number(!a.opened) - Number(!b.opened))
  }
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
  all('[data-drag-item]').forEach((handle) => {
    handle.ondragstart = (event) => {
      const id = Number(handle.dataset.dragItem)
      const checked = all('.pick:checked').map((input) => Number(input.value))
      event.dataTransfer.setData(itemDragType, (checked.includes(id) ? checked : [id]).join(','))
      event.dataTransfer.effectAllowed = 'copy'
    }
  })
  for (const i of rows) {
    const key = rowKey(i)
    async function join() {
      if (i.id) return i.id
      let id = await api('join/' + i.paper, {})
      lib = await api('library')
      syncMaterials()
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
    bind('drop' + key, () => confirmTrashItems([i.id]))
  }
}
function admin(i) {
  show(
    `<p>${mathProse(i.title, true)}</p><label>操作原因${field('reason', '记录在审计日志中')}</label>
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
