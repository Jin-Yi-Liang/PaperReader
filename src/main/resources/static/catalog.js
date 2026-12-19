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
let shared = false,
  recent = false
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
          change({ type, id: r.id, name: val('name'), parent: Number($('#parent')?.value) || null }),
        )
      })
      bind(
        'remove' + type + r.id,
        () => confirm('删除此分类？子文件夹将移至根目录。') && change({ type, id: r.id, remove: true }),
      )
    }
  }
  all('[data-link]').forEach(
    (e) =>
      (e.onchange = () => change({ item: id, type: e.dataset.link, id: +e.value, remove: !e.checked })),
  )
}
async function importDialog() {
  show(
    `<label>arXiv 编号或论文链接</label><div class="row">${field('source', '例如 2512.24601v3')}${btn('import', '导入', 'primary')}</div>
 <small>远程论文保存到共享库。仅支持 arXiv 与获准站点的 PDF 直链。</small>
 <div id="uploadArea">${btn('local', '选择本地 PDF', 'secondary', 'upload')}<small>仅自己可见 · 单个文件最多 32 MB</small><input type="file" id="upload" accept="application/pdf" hidden></div>
 <div id="busy" role="status"></div><div id="imports"></div>`,
    '导入文献',
  )
  async function bring(path, data) {
    let status = $('#busy'),
      controls = [$('#local'), $('#import')]
    controls.forEach((b) => (b.disabled = true))
    status.textContent = '正在获取并校验论文…'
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
  $('#upload').onchange = (e) => {
    let f = new FormData()
    f.append('file', e.target.files[0])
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
            `<div class="entry row between"><span>${esc(i.input)}</span><small>${{ DONE: '已导入', FAILED: '失败', RUNNING: '进行中' }[i.status] || esc(i.status)}</small></div>`,
        )
        .join('') +
      '</details>'
}
async function library(publicView = false, onlyRecent = false) {
  shared = publicView
  recent = onlyRecent
  lib = await api('library')
  page(
    `<div class="toolbar"><h1>${shared ? '共享论文' : recent ? '最近阅读' : '我的文献'} <small id="count"></small></h1>
 <div class="search">${icon('search')}${field('search', '搜索标题、作者、编号或期刊', 'search')}</div>
 ${btn('bring', '导入文献', 'primary', 'add')}</div>
 <div id="batch" hidden></div><div id="items"></div>`,
    shared ? 'shared' : recent ? 'recent' : 'library',
  )
  bind('bring', importDialog)
  $('#search').oninput = renderItems
  renderFilters()
  renderItems()
}
function renderFilters() {
  if (shared) return
  let f = $('#folder')?.value,
    t = $('#tag')?.value
  $('#filters').innerHTML =
    `<div class="row between"><small>文献分类</small>${glyph('organize', 'settings', '管理分类')}</div>
 <label>${icon('folder')}<select aria-label="文件夹" id="folder">${options([[0, '所有文件夹'], ...names()], f)}</select></label>
 <label>${icon('tag')}<select aria-label="标签" id="tag">${options([[0, '所有标签'], ...lib.tags.map((t) => [t.id, t.name])], t)}</select></label>`
  for (let id of ['folder', 'tag']) $('#' + id).onchange = renderItems
  bind('organize', () => categories())
}
function batch() {
  let picked = all('.pick:checked').map((e) => +e.value)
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
function entry(i) {
  let tags = shared
    ? ''
    : lib.tagsOf
        .filter((t) => t.item === i.id)
        .map((t) => `<span class="badge">${esc(lib.tags.find((x) => x.id === t.tag)?.name)}</span>`)
        .join('')
  let menu = shared
    ? user.admin
      ? btn('admin' + i.id, '管理资源', 'subtle', 'settings')
      : ''
    : btn('sort' + i.id, '整理文献', 'subtle', 'folder') +
      btn('drop' + i.id, i.personal ? '删除私人文件' : '移出文献库', 'danger', 'bin')
  return `<div class="paper-row">
 ${shared ? icon('file') : `<input type="checkbox" aria-label="选择 ${esc(i.title)}" class="pick" value="${i.id}">`}
 <div class="row-title">${btn('open' + i.id, (i.active === false ? '[已下架] ' : '') + i.title, 'title')}${tags}</div>
 <span class="origin">${esc(i.personal ? '私人 PDF' : i.arxiv || 'PDF')}</span>
 <span class="authors" title="${esc([i.authors, i.doi, i.venue].filter(Boolean).join(' · '))}">${esc(i.authors || '—')}</span>
 <time>${esc((shared ? i.venue : i.opened?.slice(0, 10)) || '—')}</time>
 ${menu ? `<details class="popup"><summary aria-label="更多操作" title="更多操作">${icon('more')}</summary><div>${menu}</div></details>` : ''}</div>`
}
function renderItems() {
  if (!$('#items')) return
  let folder = +($('#folder')?.value || 0),
    tag = +($('#tag')?.value || 0)
  let rows = (shared ? lib.shared : lib.items).filter(
    (i) =>
      [i.title, i.arxiv, i.authors, i.doi, i.venue]
        .join(' ')
        .toLowerCase()
        .includes(val('search').toLowerCase()) &&
      (!recent || i.opened) &&
      (!folder || lib.foldersOf.some((x) => x.item === i.id && x.folder === folder)) &&
      (!tag || lib.tagsOf.some((x) => x.item === i.id && x.tag === tag)),
  )
  $('#count').textContent = rows.length
  $('#items').innerHTML =
    `<div class="paper-row headings"><span></span><span>论文标题</span><span>来源 / 版本</span><span class="authors">作者</span><time>${shared ? '收录' : '最近阅读 ↓'}</time></div>` +
    rows.map(entry).join('') +
    (rows.length
      ? ''
      : `<div class="empty">${icon('last')}<h2>${folder || tag || val('search') ? '未找到匹配的论文' : recent ? '还没有阅读记录' : '文献库为空'}</h2>${recent ? btn('browse', '浏览我的文献', 'link') : btn('newPaper', '导入论文', 'link')}</div>`)
  bind('browse', () => library())
  bind('newPaper', importDialog)
  all('.pick').forEach((e) => (e.onchange = batch))
  batch()
  for (let i of rows) {
    bind('open' + i.id, async () => {
      let id = i.id
      if (shared) {
        id = await api('join/' + id, {})
        lib = await api('library')
      }
      await read(id)
    })
    bind('sort' + i.id, () => categories(i.id))
    bind('admin' + i.id, () => admin(i))
    bind('drop' + i.id, async () => {
      if (confirm('确认移除条目和阅读数据？私人文件将永久删除，聊天主体保留。')) {
        await del('items/' + i.id)
        if (lastItem === i.id) lastItem = null
        lib = await api('library')
        renderItems()
      }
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
        await library(true)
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
