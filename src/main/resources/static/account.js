async function settings() {
  models = await api('models')
  let p = user.profile
  let rows = models.configs.slice()
  if (models.system)
    rows.unshift({
      id: 0,
      model: models.system,
      endpoint: '系统提供',
      is_default: !rows.some((m) => m.is_default),
    })
  page(
    `<div class="standard"><h1>设置</h1>
 <div class="setting-section"><h2>阅读偏好</h2>
 <label>回答与翻译语言 ${field('language', '语言')}</label>
 <label>正文字号 ${field('font', '12 – 36', 'number')}</label>
 <div class="actions">${btn('prefs', '保存偏好', 'primary')}</div></div>
 <div class="setting-section"><div class="row between"><h2>模型</h2>${btn('newModel', '添加模型', 'secondary', 'add')}</div>
 ${rows.map((c) => `<div class="entry row"><div class="grow"><b>${esc(c.model)}</b><br><small>${esc(c.endpoint)}</small></div>${c.is_default ? '<span class="badge">默认</span>' : btn('default' + c.id, '设为默认', 'link')}${c.id ? glyph('remove' + c.id, 'bin', '删除模型') : ''}</div>`).join('') || '<p>未配置可用模型。</p>'}
 <small>个人密钥加密保存，写入后不可查看。你可以在每次提问前切换模型。</small></div>
 <div class="setting-section"><h2>数据与隐私</h2><p>本地 PDF 仅自己可见。远程导入的文献进入共享库。发起翻译或问答时，所需内容将发送到你选择的模型。</p>
 <div class="row">${btn('myFiles', '管理文献', 'secondary') + btn('myChats', '查看会话与授权', 'secondary') + (user.admin ? btn('audit', '审计与清理记录', 'secondary') + btn('roles', '角色管理', 'secondary') : '')}</div></div></div>`,
    'settings',
  )
  bind('myFiles', () => library(null))
  bind('myChats', () => chat(globalChat || null))
  $('#language').value = p.language
  $('#font').value = p.font
  bind('prefs', async () => {
    await api('settings', { language: val('language'), font: +val('font'), mode: p.mode })
    user = await api('me')
    notify('偏好已保存')
  })
  bind('newModel', () => {
    show(
      `<div class="stack"><label>服务根地址${field('endpoint', '获准的 HTTPS 地址')}</label><label>模型名${field('modelName', '模型标识')}</label><label>API Key${field('key', '密钥仅写入一次', 'password')}</label><label><input id="primary" type="checkbox">设为默认模型</label></div><div class="actions">${btn('addModel', '保存模型', 'primary')}</div>`,
      '添加个人模型',
    )
    bind('addModel', async () => {
      let config = {
        endpoint: val('endpoint'),
        model: val('modelName'),
        key: val('key'),
        primary: $('#primary').checked,
      }
      $('#key').value = ''
      await api('models', config)
      settings()
    })
  })
  for (let c of rows) {
    bind('default' + c.id, async () => {
      await api('models/' + c.id + '/default', {})
      settings()
    })
    bind('remove' + c.id, async () => {
      if (confirm('确认删除该模型配置和密钥？')) {
        await del('models/' + c.id)
        settings()
      }
    })
  }
  bind('roles', () => {
    show(
      '<div class="stack">' +
        field('member', '目标用户名') +
        '<select id="role"><option value="admin">授予管理员权限</option><option value="user">移除管理员权限</option></select>' +
        field('why', '操作原因') +
        btn('assign', '提交更改', 'primary') +
        '</div>',
      '角色管理',
    )
    bind('assign', async () => {
      if (!confirm('确认更改 ' + val('member') + ' 的管理员权限？')) return
      await api('admin/roles', {
        username: val('member'),
        admin: val('role') === 'admin',
        reason: val('why'),
      })
      dialog.close()
      notify('角色权限已更新')
    })
  })
  bind('audit', async () => {
    let d = await api('admin/audit')
    show(
      `<h3>待清理文件</h3>${d.pending.map((r) => `<p>${r.total} 份 · 已重试 ${r.attempts} 次</p>`).join('') || '无'}
 <h3>共享库操作</h3>${d.events.map((e) => `<div class="entry"><b>${esc(e.action)} · #${e.target}</b><p>${esc(e.reason)}</p><small>${esc(e.created)} · 操作人 #${e.uid}</small></div>`).join('') || '暂无操作'}`,
      '审计记录',
      'wide',
    )
  })
}
const firstPost = {
  id: 'intro',
  created: '2026-12-20',
  username: '开发分支',
  title: '从实验阅读页到个人文献库',
  excerpt: '现在可以在 HTML 与 PDF 间切换，两种格式会分别记住阅读位置。',
  truncated: true,
  body: '现在可以在 HTML 与 PDF 间切换，两种格式会分别记住阅读位置。选中文字后，可直接高亮、写评论或打开问答。再次打开论文，点击段落旁的标记就能继续讨论。',
}
const byline = (p) => `<small>${esc(p.created.slice(0, 10))} · ${esc(p.username)}</small>`
async function blogDetail(id) {
  const back = '<a class="link" href="/?blog">← 开发日志</a>'
  try {
    const post = id === 'intro' ? firstPost : await api('blog/' + encodeURIComponent(id))
    page(
      `<article class="standard post-detail">${back}<h1>${esc(post.title)}</h1>${byline(post)}
       <div class="prose">${mathProse(post.body)}</div></article>`,
      'blog',
    )
    document.title = post.title + ' · PaperReader'
    history.replaceState(null, '', '/?blog=' + encodeURIComponent(id))
  } catch (e) {
    if (user) page(`<div class="standard">${back}<p>${esc(e.message)}</p></div>`, 'blog')
  }
}
async function blog() {
  const posts = [...(await api('blog')), firstPost]
  page(
    `<div class="standard"><div class="row between"><h1>开发日志</h1>${user.admin ? btn('composePost', '写日志', 'primary', 'edit') : ''}</div>
    ${posts
      .map(
        (p) => `<article class="post"><a href="/?blog=${p.id}">${byline(p)}
      <h2>${esc(p.title)}</h2><p>${esc(p.excerpt)}${p.truncated ? '…' : ''}</p><span>阅读全文 →</span></a></article>`,
      )
      .join('')}</div>`,
    'blog',
  )
  history.replaceState(null, '', '/?blog')
  bind('composePost', () => {
    show(
      field('postTitle', '日志标题') +
        '<textarea id="postBody" rows="10" placeholder="更新内容"></textarea><div class="actions">' +
        btn('publish', '发布', 'primary') +
        '</div>',
      '写开发日志',
    )
    bind('publish', async () => {
      await api('blog', { title: val('postTitle'), body: val('postBody') })
      blog()
    })
  })
}
