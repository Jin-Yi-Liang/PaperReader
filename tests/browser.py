"""Requires an isolated local server configured per README and the local stub."""

import io
import os
import uuid

from playwright.sync_api import expect, sync_playwright
from reportlab.pdfgen.canvas import Canvas


def sample():
    out = io.BytesIO()
    c = Canvas(out)
    for i in range(4):
        c.bookmarkPage(str(i))
        c.addOutlineEntry(f"Chapter {i + 1}", str(i))
        c.drawString(20, 750, f"page {i} repeated text and repeated text")
        if i == 0:
            c.linkRect("Chapter 3", "2", (20, 744, 110, 763), thickness=0)
        for j in range(26):
            c.drawString(20, 710 - j * 24, f"Line {j} sample")
        c.showPage()
    c.save()
    return out.getvalue()


def check_reader_math(page):
    # A detached KaTeX tree cannot reveal line breaks caused by the reader stylesheet.
    page.evaluate(r"""async () => {
        const tex = '\\lambda\\text{-}\\textsf{RLM}'
        const text = 'We introduce ' + tex + '.'
        const start = text.indexOf(tex), end = start + tex.length
        const block = { text, images: [], formulas: [{start, end, text: tex}] }
        const root = document.createElement('div')
        root.id = 'math-fixture'
        root.innerHTML = ['p', 'h2'].map((kind, i) => blockHTML({...block, kind}, i)).join('')
        root.insertAdjacentHTML('beforeend', mathProse('$x^2$ and $$\\frac{1}{2}$$'))
        document.body.append(root)
        await document.fonts.ready
    }""")
    fixture = page.locator("#math-fixture")
    try:
        for kind in ("p", "h2"):
            formula = fixture.locator(f".text.{kind} .source-formula")
            left = formula.locator(".mathnormal").bounding_box()
            right = formula.locator(".textsf").bounding_box()
            assert right["x"] > left["x"] + left["width"]
            assert abs(left["y"] + left["height"] / 2 - right["y"] - right["height"] / 2) < 3
            assert formula.evaluate("""f => {
                const prose = getComputedStyle(f.parentElement)
                const label = getComputedStyle(f.querySelector('.textsf'))
                const symbol = getComputedStyle(f.querySelector('.mathnormal'))
                return label.fontSize === prose.fontSize && label.fontFamily === prose.fontFamily
                    && label.fontWeight === prose.fontWeight && symbol.fontSize === prose.fontSize
                    && symbol.fontFamily.includes('KaTeX_Math')
            }""")
            assert formula.evaluate("""f => {
                const root = f.parentElement, inside = f.querySelector('.textsf').firstChild
                const start = sourceOffset(root, inside, 1, false)
                const end = sourceOffset(root, inside, 2, true)
                return start === 'We introduce '.length && end === start + f.title.length
            }""")
        assert fixture.evaluate("""root => {
            const size = el => parseFloat(getComputedStyle(el).fontSize)
            const inline = root.querySelector(':scope > .katex')
            return size(inline) === size(root)
                && size(inline.querySelector('.msupsub .sizing')) < size(inline)
                && size(root.querySelector('.katex-display > .katex')) > size(inline)
        }""")
    finally:
        fixture.evaluate("el => el.remove()")


def check_catalog_math(page):
    page.evaluate(r"""async () => {
        const root = document.createElement('div')
        root.id = 'catalog-fixture'
        const title = 'The $\\mathbf{Y}$-Combinator with $\\lambda$ & <i>'
        root.innerHTML = entry({id: 991, title}) +
            entry({paper: 992, title: 'Cost $5 and $10', active: false})
        document.body.append(root)
        await document.fonts.ready
    }""")
    fixture = page.locator("#catalog-fixture")
    try:
        label = "The Y-Combinator with λ & <i>"
        button = fixture.locator("#open991")
        expect(button).to_have_accessible_name(label)
        expect(fixture.locator(".row-title").first).to_have_attribute("title", label)
        expect(fixture.locator(".pick")).to_have_accessible_name("选择 " + label)
        expect(button.locator("i")).to_have_count(0)
        expect(fixture.locator("#openpaper992")).to_have_text("[已下架] Cost $5 and $10")
        for view in ("", "cards"):
            fixture.evaluate("(el, view) => el.className = view", view)
            expect(button.locator(".katex-html")).to_have_text(["Y", "λ"])
            assert button.evaluate("""el => [...el.querySelectorAll('.katex, .katex span')]
                .every(n => getComputedStyle(n).webkitLineClamp === 'none')""")
    finally:
        fixture.evaluate("el => el.remove()")


def check_structured_reader(page):
    page.evaluate(r"""async () => {
        const tex = '\\addcontentsline{lla}{section}{a{b}}\\mathds{1}'
        const prefix = 'Table 1\nA | B | '
        const text = prefix + tex, start = prefix.length, end = text.length
        const cell = {type:'td', start, end, children:[{type:'strong',start,end}]}
        const block = {kind:'table', text, images:[], formulas:[{start,end,text:tex}],
            layout:[{type:'caption',start:0,end:7},
                {type:'table',start:8,end,children:[{type:'tr',start:8,end,children:[
                    {type:'th',start:8,end:13,colspan:2}, cell
                ]}]}]}
        const root = document.createElement('div')
        root.id = 'layout-fixture'
        root.style.width = '280px'
        root.innerHTML = blockHTML(block, 0)
        const algorithm = {
            kind:'table', text:'Algorithm 1\nif\nreturn\nAlgorithm 2\nend', images:[], formulas:[],
            layout:[
                {type:'algorithm', start:0, end:21, children:[
                    {type:'caption', start:0, end:11}, {type:'line', start:12, end:14},
                    {type:'line', start:15, end:21, indent:2}
                ]},
                {type:'algorithm', start:22, end:37, children:[
                    {type:'caption', start:22, end:33}, {type:'line', start:34, end:37}
                ]}
            ]
        }
        root.insertAdjacentHTML('beforeend', blockHTML(algorithm, 1))
        document.body.append(root)
        await document.fonts.ready
    }""")
    fixture = page.locator("#layout-fixture")
    try:
        expect(fixture.locator(".paper-caption").first).to_have_css("text-align", "left")
        expect(fixture.locator(".paper-algorithm")).to_have_count(2)
        assert fixture.locator(".paper-algorithm").first.evaluate("""el => {
            const [a,b] = el.querySelectorAll('.paper-line')
            return parseFloat(getComputedStyle(a).paddingLeft) < parseFloat(getComputedStyle(b).paddingLeft)
        }""")
        expect(fixture.locator("th")).to_have_text("A | B")
        expect(fixture.locator("th")).to_have_attribute("colspan", "2")
        expect(fixture.locator("td strong .katex")).to_have_count(1)
        assert fixture.locator(".text.table").first.evaluate("""root => {
            const formula = root.querySelector('.source-formula')
            const inside = formula.querySelector('.katex-html')
            const left = root.querySelector('th span').firstChild
            const start = sourceOffset(root, left, 2, false)
            const end = sourceOffset(root, inside, 0, true)
            const [a, i] = sourcePoint(root, start, false)
            const [b, j] = sourcePoint(root, end, true)
            return start === 10 && a === left && i === 2
                && sourceOffset(root, inside, 0, false) === 16
                && end === 16 + formula.title.length && b.contains(formula) && j === 1
        }""")
    finally:
        fixture.evaluate("el => el.remove()")


def run(browser):
    assert os.environ["PAPERREADER_TEST"] == "isolated"
    page = browser.new_page(viewport={"width": 1440, "height": 900})
    errors = []
    page.on("pageerror", lambda e: errors.append(str(e)))
    page.set_default_timeout(30000)
    page.goto(
        "http://127.0.0.1:" + os.environ["SERVER_PORT"] + "/",
        wait_until="domcontentloaded",
    )
    click, fill, node = page.click, page.fill, page.locator

    def check_layout():
        overflow = page.evaluate("""() => [
            document.documentElement, ...document.querySelectorAll(
                '.catalog-toolbar, .paper-row, .readerbar, .reading-tools, .pdfbar, .rail, ' +
                '#assistantPanel, .assistant-bar, .composer, .category-row, .trash-row'
            )
        ].filter(e => e.clientWidth && e.scrollWidth > e.clientWidth + 1)
         .map(e => [e.id || e.className || e.tagName, e.clientWidth, e.scrollWidth])""")
        assert not overflow, overflow

    def check_picker(selector):
        if not page.evaluate("CSS.supports('appearance: base-select')"):
            return
        control = node(selector)
        control.click()
        expect(control).to_have_css("appearance", "base-select")
        assert control.evaluate("""e => e.matches(':open') &&
            getComputedStyle(e, '::picker(select)').borderRadius === '12px' &&
            [...e.options].every(option => {
                const r = option.getBoundingClientRect()
                return r.width > 0 && r.left >= 0 && r.right <= innerWidth
            })""")
        page.keyboard.press("Escape")
        expect(control).to_be_visible()
        assert not control.evaluate("e => e.matches(':open')")

    name = "ui" + uuid.uuid4().hex[:10]
    expect(node("#arc-stage")).to_be_visible()
    assert page.evaluate(
        "document.querySelector('#showcase').getBoundingClientRect().bottom === innerHeight"
    )
    expect(node("#arc-hint")).to_have_count(0)
    check_reader_math(page)
    check_structured_reader(page)
    assert page.evaluate(r"""() => {
        const rendered = text => {
            const container = document.createElement('div')
            container.innerHTML = mathProse(text)
            return { hasMath: !!container.querySelector('.katex'), text: container.textContent }
        }
        const currency = 'The costs are $5 and $10'
        const escaped = 'Costs are \\$5 and \\$10'
        const inline = 'Solve $x^2+y^2=1$'
        const display = 'Solve $$x^2+y^2=1$$'
        const mixed = 'Costs $5. Solve $x^2=1$.'
        const title = mathTitle('The $\\mathbf{Y}$ & $$\\lambda$$ <i>')
        const ref = '\\textsc{Table}\\,\\ref{tab:a}'
        const table = document.createElement('span')
        table.innerHTML = sourceHtml({ text: ref, kind: 'p', formulas: [
            { start: 0, end: ref.length, text: ref, renderTex: '\\textsc{Table}\\,{1}' }
        ] })
        const rgb = '\\leftarrow\\{\\texttt{Finish},\\,{\\color[rgb]{0.7852,0,0.7852}\\texttt{sub\\_LLM}}\\}'
        const text = 'before ' + rgb + ' after'
        const start = text.indexOf(rgb), end = start + rgb.length
        const root = document.createElement('span')
        root.innerHTML = sourceHtml({ text, kind: 'table', formulas: [{ start, end, text: rgb }] })
        const formula = root.querySelector('.source-formula')
        const math = formula?.querySelector('.katex')
        return !rendered(currency).hasMath && rendered(currency).text === currency
            && !rendered(escaped).hasMath && rendered(inline).hasMath && rendered(display).hasMath
            && rendered(mixed).hasMath && !!math && formula.title === rgb
            && title.text === 'The Y & λ <i>' && !title.html.includes('<i>')
            && mathTitle('$\\frac{1}{2}$').text === '\\frac{1}{2}'
            && !title.html.includes('katex-display') && title.html.includes('katex-mathml')
            && table.querySelector('.katex-html')?.textContent === 'Table1'
            && table.querySelector('.source-formula').title === ref
            && rendered('$T(n\\k{)}$').hasMath
            && sourceOffset(root, math, 0, false) === start && sourceOffset(root, math, 0, true) === end
    }""")
    page.press("#arc-stage", "ArrowRight")
    page.set_viewport_size({"width": 390, "height": 844})
    assert node("#signin").bounding_box()["y"] < 600
    check_layout()
    page.set_viewport_size({"width": 1440, "height": 900})
    click("#signup")
    expect(node("#signin")).to_have_text("注册并登录")
    fill("#username", name)
    fill("#password", uuid.uuid4().hex)
    click("#signin")
    expect(node("#catalogTitle")).to_have_text("最近阅读")
    expect(node("#count")).to_have_text("0 篇")
    check_catalog_math(page)
    click("#sortMenu summary")
    expect(node("#sortMenu button")).to_have_count(6)
    expect(node('#sortMenu [aria-pressed="true"]')).to_have_text("最近阅读")
    page.keyboard.press("Escape")
    expect(node("#sortMenu .segment")).to_be_hidden()
    expect(node("#sortMenu summary")).to_be_focused()
    click("#assistantToggle")
    check_picker("#model")
    check_picker("#goal")
    page.select_option("#goal", "ANALYZE")
    expect(node("#send")).to_be_disabled()
    expect(node("#scopePrompt")).to_be_visible()
    check_layout()
    click("#closeAssistant")
    expect(node("#catalogSearchBar")).to_be_hidden()
    click("#discover")
    expect(node("#filterMenu")).to_be_hidden()
    page.keyboard.press("/")
    expect(node("#search")).to_be_focused()
    fill("#search", "2402.08954")
    expect(node("#items .title")).to_have_count(1)
    page.press("#search", "Escape")
    expect(node("#catalogSearchBar")).to_be_hidden()
    click("#displayMenu summary")
    click("#grid")
    expect(node("#items")).to_have_class("cards")
    click("#displayMenu summary")
    click("#list")
    click('#workspace [data-folder="0"]')
    expect(node("#catalogTitle")).to_have_text("最近阅读")
    expect(node("#items .title")).to_have_count(0)
    click("#bring")
    fill("#source", "https://arxiv.org/abs/2402.08954v1")
    click("#import")
    expect(node("#HTML")).to_be_visible(timeout=80000)
    if not node("#HTML.active").count():
        click("#HTML")
    expect(node("#chapterToggle")).to_be_visible()
    click("#chapterToggle")
    expect(node("#chapterList button").first).to_be_visible()
    click("#closeChapters")
    citation = node(".text.p .paper-ref[data-block]").first
    citation.evaluate("e => e.scrollIntoView({block:'center'})")
    destination = node("#block" + citation.get_attribute("data-block"))
    citation.click()
    expect(destination).to_be_in_viewport()
    click("#returnReference")
    expect(citation).to_be_in_viewport()
    expect(node("#returnReference")).to_be_hidden()
    sizes = "() => [...document.querySelectorAll('.text.h1,.text.div,.text.address,.text.p')].slice(0,8).map(e => parseFloat(getComputedStyle(e).fontSize))"
    before = page.evaluate(sizes)
    click("#larger")
    after = page.evaluate(sizes)
    assert before and all(y > x for x, y in zip(before, after))
    click("#smaller")
    item = page.url.split("read=")[1].split("&")[0]
    expect(node("#translationsTab")).to_have_count(0)
    expect(node("#fullEntry")).to_be_visible()
    click("#analyze")
    expect(node("#scopeCount")).to_have_text("1 篇")
    assert not node("#scope").evaluate("e=>e.open")
    assert node(".scope:checked").input_value() == item
    assert "研究问题" in node("#question").input_value()
    click("#closeAssistant")
    page.set_viewport_size({"width": 390, "height": 844})
    page.evaluate("document.querySelector('#block12').scrollIntoView()")
    page.wait_for_timeout(650)
    pos = page.evaluate("getPosition()")
    assert pos["block"] > 5
    expect(node("#PDF")).to_be_visible(timeout=120000)
    expect(node("#HTML")).to_have_class("active")
    click("#PDF")
    expect(node("#block0 .surface[data-ready] canvas")).to_be_visible(timeout=20000)
    expect(node("aside")).to_be_hidden()
    assert page.evaluate("document.documentElement.scrollWidth") == 390
    page.set_viewport_size({"width": 1440, "height": 900})
    click("#nextPage")
    expect(node("#pageNo")).to_have_value("2")
    expect(node("#block1 .surface[data-ready] canvas")).to_be_visible()
    page.evaluate("document.querySelector('#block1').scrollIntoView()")
    page.wait_for_timeout(650)
    pdf_pos = page.evaluate("getPosition()")
    click("#HTML")
    expect(node("#chapterToggle")).to_be_visible()
    expect(node("#HTML")).to_have_class("active")
    assert abs(page.evaluate("getPosition().block") - pos["block"]) <= 1
    click("#PDF")
    expect(node("#PDF")).to_have_class("active")
    expect(node("#block1 .surface[data-ready] canvas")).to_be_visible(timeout=20000)
    assert page.evaluate("getPosition().block") == pdf_pos["block"] == 1
    click("#backLib")
    click("#newFolder")
    fill("#folderName", "Reading")
    click("#saveFolder")
    expect(node("dialog")).to_be_hidden()
    click("#items .popup summary")
    click("#sort" + item)
    click("[data-link=folder]")
    expect(node("[data-link=folder]")).to_be_checked()
    click("dialog form button")
    click("#items .popup summary")
    click("#tags" + item)
    click("#tagnew")
    fill("#name", "NLU")
    click("#save")
    expect(node("[data-link=tag]")).to_be_checked()
    expect(node("#items")).to_contain_text("NLU")
    click("dialog form button")
    click('#workspace [aria-label="Reading"]')
    expect(node("#catalogTitle")).to_have_text("Reading")
    expect(node('#workspace [aria-current="true"] .folder-initials')).to_have_text("Re")
    click("#newFolder")
    expect(node("#createFolder select")).to_have_count(0)
    fill("#folderName", "Another top-level folder")
    click("#saveFolder")
    expect(node('#workspace > .tree-node [aria-label="Another top-level folder"]')).to_be_visible()
    expect(node("#catalogTitle")).to_have_text("Reading")
    reading_row = node("#workspace .tree-row").filter(has=node('[data-folder][aria-label="Reading"]'))
    add_child = reading_row.get_by_role("button", name="在 Reading 下新建子文件夹")
    actions = reading_row.locator(".folder-actions")
    node("#catalogTitle").hover()
    expect(actions).to_have_css("opacity", "0")
    reading_row.hover()
    expect(actions).to_have_css("opacity", "1")
    reading_row.get_by_role("button", name="Reading", exact=True).click()
    node("#catalogTitle").hover()
    expect(actions).to_have_css("opacity", "0")
    reading_row.hover()
    expect(actions).to_have_css("opacity", "1")
    add_child.click()
    expect(node("#createFolder select")).to_have_count(0)
    fill("#folderName", "Nested")
    click("#saveFolder")
    nested = node('#workspace .tree-children [data-folder][aria-label="Reading / Nested"]')
    expect(nested.locator(".folder-label")).to_have_text("Nested")
    click(".tree-toggle")
    expect(nested).to_be_hidden()
    click(".tree-toggle")
    nested.click()
    expect(node("#catalogTitle")).to_have_text("Reading / Nested")
    click('#workspace [aria-label="Reading"]')
    click("#toggleLibrarySearch")
    fill("#search", "2402.08954")
    click("#filterMenu summary")
    expect(node("#libraryFilters label")).to_have_count(1)
    with page.expect_response(lambda r: "/api/library?" in r.url and "tag=" in r.url):
        click("#libraryFilters input")
    expect(node("#search")).to_have_value("2402.08954")
    click("#toggleLibrarySearch")
    expect(node(".pick")).to_have_count(1)
    expect(node("#filterLabel")).to_have_text("筛选 · 1")
    click("#filterMenu summary")
    with page.expect_response(
        lambda r: "/api/library?" in r.url and "tag=" not in r.url
    ):
        click("#libraryFilters input")
    expect(node("#filterLabel")).to_have_text("筛选")
    click("#libraryFilters input")
    click("#resetFilters")
    expect(node("#filterLabel")).to_have_text("筛选")
    click("#collapse")
    expect(node("#collapse")).to_have_attribute("aria-expanded", "false")
    expect(node("#sidebar-account")).to_be_visible()
    click("#sidebar-account")
    expect(node("#collapse")).to_have_attribute("aria-expanded", "true")
    click('#workspace [data-folder="0"]')
    click("#bring")
    click("#imports summary")
    expect(node("#imports button").first).to_be_visible()
    page.set_input_files(
        "#upload",
        {"name": "local.pdf", "mimeType": "application/pdf", "buffer": sample()},
    )
    expect(node("#block0 .surface[data-ready] canvas")).to_be_visible(timeout=20000)
    expect(node("#block0 .textLayer")).to_contain_text("repeated text")
    # Click through the selectable text layer, as a real mouse would.
    link = node("#block0 .pdf-link")
    expect(link).to_be_in_viewport()
    rect = link.bounding_box()
    page.mouse.click(rect["x"] + rect["width"]/2, rect["y"] + rect["height"]/2)
    expect(node("#pageNo")).to_have_value("3")
    click("#returnReference")
    expect(node("#pageNo")).to_have_value("1")
    click("#academic")
    expect(node("#public")).to_contain_text("私人文件")
    click("dialog form button")
    click("#chapterToggle")
    expect(node("#chapterList button")).to_have_count(4)
    click("#chapterList button[data-chapter='1']")
    expect(node("#pageNo")).to_have_value("2")
    click("#closeChapters")
    click("#assistantToggle")
    expect(node("#assistantPanel")).to_be_visible()
    handle = node("#assistantResize")
    original_width = node("#assistantPanel").bounding_box()["width"]
    grip = handle.bounding_box()
    page.mouse.move(grip["x"] + 5, 250)
    page.mouse.down()
    page.mouse.move(grip["x"] - 115, 250, steps=6)
    page.mouse.up()
    expect(node("#assistantPanel")).to_have_css("width", f"{int(original_width + 120)}px")
    handle.press("End")
    assert node(".reading").bounding_box()["width"] >= 480
    handle.dblclick()
    expect(node("#assistantPanel")).to_have_css("width", f"{int(original_width)}px")
    for width in (1440, 1001, 641, 390, 320):
        page.set_viewport_size({"width": width, "height": 844})
        assert handle.is_visible() == (width > 1000)
        check_layout()
        assert page.evaluate("""() => {
            const rail = document.querySelector('.rail').getBoundingClientRect()
            const toggle = document.querySelector('#assistantToggle').getBoundingClientRect()
            const notes = document.querySelector('#railnotes').getBoundingClientRect()
            return toggle.left >= rail.left && toggle.right <= rail.right &&
                toggle.bottom <= rail.bottom && (toggle.top >= notes.bottom || toggle.left >= notes.right)
        }""")
    click("#assistantToggle")
    expect(node("#assistantPanel")).to_be_hidden()
    page.set_viewport_size({"width": 1440, "height": 900})
    fill("#pageNo", "3")
    page.press("#pageNo", "Enter")
    expect(node("#block2 .surface[data-ready] canvas")).to_be_visible()
    assert page.evaluate("getPosition().block") == 2
    click("#prevPage")
    assert page.evaluate("getPosition().block") == 1
    click("#prevPage")
    assert page.evaluate("getPosition().block") == 0
    click("#zoomIn")
    expect(node("#zoom")).to_have_text("115%")
    click("#zoom")
    expect(node("#zoom")).to_have_text("100%")
    expect(node("#HTML")).to_have_count(0)
    click("#pdfView")
    assert node("iframe").get_attribute("src").endswith("#page=1")
    click("dialog form button")

    def until(expression):
        for _ in range(100):
            if page.evaluate(expression):
                return
            page.wait_for_timeout(50)
        raise AssertionError(expression)

    def select_repeat():
        # Let the reader's ResizeObserver invalidate the old PDF text layer after a panel closes.
        page.evaluate("() => new Promise(done => requestAnimationFrame(() => requestAnimationFrame(done)))")
        until("pdfReader?.layouts.has(0)")
        page.evaluate("""() => {
          const n=document.querySelector('#text0 span').firstChild
          const i=n.data.lastIndexOf('repeated text')
          getSelection().setBaseAndExtent(n,i,n,i+13)
          n.parentElement.dispatchEvent(new MouseEvent('mouseup',{bubbles:true}))
        }""")
        expect(node("#tools")).to_be_visible()
        assert page.evaluate("selection.quote") == "repeated text"
        assert page.evaluate("selection.start") == len("page 0 repeated text and ")

    select_repeat()
    click("#highlight")
    expect(node("#unmark0")).to_be_attached()
    expect(node("aside")).to_be_hidden()
    click("#comment")
    fill("#remark", "checked comment")
    click("#saveRemark")
    expect(node("#history")).to_contain_text("checked comment")
    click("#translate")
    expect(node("#translationPreview")).to_contain_text("mock test")
    click("#sideHere")
    expect(node("aside")).to_be_visible()
    expect(node("#translations")).to_contain_text("mock test")
    click("#translations [id^=floatT]")
    expect(node("#translationPreview")).to_contain_text("mock test")
    click("#sideHere")
    expect(node("#translations details")).to_have_count(1)
    click("#closePane")
    select_repeat()
    click("#ask")
    expect(node("#assistantTitle")).to_have_text("选区问答")
    assert "选中" in node("#question").input_value()

    def check_markdown():
        reply = node(".answer .prose").first
        expect(reply.locator("strong")).to_have_text("结论的不确定性说明")
        expect(reply.locator("ul li")).to_have_count(2)
        expect(reply.locator("ol li")).to_have_count(2)
        expect(reply.locator("h3")).to_have_text("示例")
        expect(reply.locator("td")).to_have_count(2)
        expect(reply.locator("pre code")).to_contain_text('print("$x$ **raw**")')
        expect(reply.locator("li code")).to_have_text("**代码**")
        expect(reply.locator(".katex")).to_have_count(4)
        expect(reply.locator(".katex-display")).to_have_count(1)
        expect(reply.locator("img, script")).to_have_count(0)
        expect(reply.locator("a")).to_have_count(1)
        expect(reply.locator("a")).to_have_attribute("rel", "noopener noreferrer")

    fill("#question", "What is selected?")
    click("#send")
    expect(node(".answer")).to_contain_text("mock test")
    check_markdown()
    click("#closeAssistant")
    page.reload(wait_until="domcontentloaded")
    expect(node("#history")).to_contain_text("checked comment")
    expect(node("aside")).to_be_hidden()
    click("#railhistory")
    until("pdfReader?.layouts.has(0)")
    click("#jump2")
    until("CSS.highlights.has('focus')")
    assert page.evaluate("[...CSS.highlights.get('focus')][0].startOffset") == len(
        "page 0 repeated text and "
    )
    expect(node("#pin2")).to_have_attribute("title", "What is selected?")
    assert page.evaluate("!CSS.highlights.has('questions') && CSS.highlights.has('annotations')")
    click("#pin2")
    expect(node("#assistantPanel")).to_be_visible()
    expect(node(".answer")).to_have_count(1)
    check_markdown()
    click("#toggleThreads")
    expect(node("#threadMode")).to_have_value("paper")
    check_picker("#threadMode")
    fill("#threadQuery", "Chapter 1")
    expect(node("[data-chat]").first).to_contain_text("第 1 页")
    click("#toggleThreads")
    expect(node(".runs, a[href^='/api/files/']")).to_have_count(0)
    expect(node("#connector")).to_have_count(0)
    click("#chapterToggle")
    expect(node("#chapterPane")).to_be_visible()
    click("#closeChapters")
    fill("#question", "continue")
    click("#send")
    expect(node(".answer")).to_have_count(2)
    click("#closeAssistant")
    select_repeat()
    click("#ask")
    expect(node("#assistantTitle")).to_have_text("选区问答")
    fill("#question", "Another question")
    click("#send")
    expect(node(".answer")).to_contain_text("mock test")
    click("#closeAssistant")
    expect(node("#block0 .pin")).to_have_count(1)
    expect(node("#block0 .pin")).to_have_text("2")
    click("#block0 .pin")
    expect(node(".question-list:visible button")).to_have_count(2)
    node(".question-list button").filter(has_text="What is selected?").click()
    expect(node(".answer")).to_have_count(2)
    click("#closeAssistant")
    click("#backLib")
    click("#assistantToggle")
    click("#newChat")
    assert not node("#scope").evaluate("e=>e.open")
    expect(node(".scope:checked")).to_have_count(0)
    fill("#question", "global topic")
    click("#send")
    expect(node(".answer")).to_have_count(1)
    check_markdown()
    click("#closeAssistant")
    expect(node("#items .title").first).to_have_text("local.pdf")
    click("#open" + item)
    expect(node("#HTML")).to_be_visible()
    click("#assistantToggle")
    expect(node("#assistantPanel")).to_contain_text("global topic")
    click("#closeAssistant")
    click("#railtranslations")
    check_picker("#readerModel")
    expect(node("#mode")).to_be_hidden()
    translations_sent = []

    def count_translations(request):
        if request.method == "POST" and request.url.endswith("/translate"):
            translations_sent.append(request.url)

    page.on("request", count_translations)
    click("#para0")
    expect(node("#translationPreview")).to_be_visible()
    click("#replaceHere")
    expect(node("#text0")).to_be_hidden()
    expect(node("#readerMode, #mode, #toggleTranslations, .toggle-translation")).to_have_count(0)
    picker = node("#block0 .translation-place")
    node("#larger").hover()
    expect(picker).to_have_css("opacity", "0")
    node("#block0 .inline").hover()
    expect(picker).to_have_css("opacity", "1")
    picker.select_option("ORIGINAL")
    expect(node("#text0")).to_be_visible()
    expect(node("#block0 .inline")).to_have_count(0)
    node("#text0").hover()
    picker.select_option("RESUME")
    expect(node("#text0")).to_be_hidden()
    node("#block0 .inline").hover()
    picker.select_option("APPEND")
    expect(node("#text0")).to_be_visible()
    expect(node("#block0 .inline")).to_contain_text("mock test")
    node("#block0 .inline").hover()
    picker.select_option("SIDE")
    expect(node("#block0 .inline")).to_have_count(0)
    expect(node("#translations details")).to_have_count(1)
    node("#translations .translation").hover()
    page.select_option("#translations .translation-place", "APPEND")
    expect(node("#text0")).to_be_visible()
    page.evaluate("""() => {
      const a=document.querySelector('#text0').firstChild,b=document.querySelector('#text1').firstChild
      getSelection().setBaseAndExtent(a,1,b,5)
      a.parentElement.dispatchEvent(new MouseEvent('mouseup',{bubbles:true}))
    }""")
    click("#translate")
    expect(node("#translations details")).to_have_count(2)
    click("#closePreview")
    click("#closePane")
    # When the model omits citation markers, the original links must still work.
    index = citation.evaluate("a => a.closest('.text').dataset.index")
    click("#para" + index)
    click("#replaceHere")
    translated_ref = node(f"#block{index} .translation-refs a[data-block]").first
    expect(translated_ref).to_have_attribute("data-block", citation.get_attribute("data-block"))
    translated_ref.click()
    expect(destination).to_be_in_viewport()
    click("#returnReference")
    expect(translated_ref).to_be_in_viewport()
    page.reload(wait_until="domcontentloaded")
    expect(translated_ref).to_be_visible()
    expect(node("#block0 .inline")).to_be_visible()
    node(f"#block{index} .inline").hover()
    page.select_option(f"#block{index} .inline .translation-place", "ORIGINAL")
    expect(citation).to_be_visible()
    expect(node("#block0 .inline")).to_be_visible()
    page.remove_listener("request", count_translations)
    assert len(translations_sent) == 3
    # Overlapping selections in an HTML paragraph must not push the next block down.
    block = page.evaluate("""() => [...document.querySelectorAll('.text.p')]
        .find(el => el.firstChild?.nodeType === Node.TEXT_NODE && el.firstChild.length >= 5)
        .dataset.index""")
    paragraph = node("#text" + block)
    marker = node(f"#block{block} .pin")
    original_height = node(f"#block{block}").bounding_box()["height"]
    for start in (0, 1):
        paragraph.evaluate("el => el.scrollIntoView({block:'start'})")
        page.wait_for_timeout(50)
        paragraph.evaluate("""(el, start) => {
            const n = el.firstChild
            getSelection().setBaseAndExtent(n,start,n,start + 4)
            el.dispatchEvent(new MouseEvent('mouseup',{bubbles:true}))
        }""", start)
        click("#ask")
        expect(node("#assistantTitle")).to_have_text("选区问答")
        fill("#question", f"Overlapping question {start}")
        click("#send")
        expect(node(".answer")).to_contain_text("mock test")
        click("#closeAssistant")
    expect(marker).to_have_text("2")
    assert node(f"#block{block}").bounding_box()["height"] == original_height
    marker.click()
    choices = node(".question-list:visible button")
    expect(choices).to_have_count(2)
    choices.filter(has_text="Overlapping question 1").hover()
    until("CSS.highlights.has('focus') && [...CSS.highlights.get('focus')][0].startOffset === 1")
    page.keyboard.press("Escape")
    expect(choices).to_have_count(0)
    until("!CSS.highlights.has('focus')")
    click("#railnotes")
    click("#note")
    fill("#nt", "A note")
    fill("#nb", "Notebook text")
    click("#saveNote")
    expect(node("#notes")).to_contain_text("A note")
    click("#backLib")
    click("#assistantToggle")
    click("#toggleThreads")
    node("[data-chat]").filter(has_text="global topic").click()
    expect(node("#assistantPanel")).to_be_visible()
    expect(node(".messages")).to_contain_text("global topic")
    click("#newChat")
    expect(node("#assistantPanel .hint")).to_be_visible()
    fill("#question", "stream demo")
    page.press("#question", "Enter")
    # A streamed summary can be replaced by the next chunk between assertion retries.
    until("document.querySelector('#publicSummary')?.textContent.includes('Checking evidence')")
    expect(node(".messages")).not_to_contain_text("private trace")
    expect(node("#liveText strong")).to_have_text("First part")
    click("#toggleThreads")
    previous = node("[data-chat]").filter(has_text="global topic")
    previous.click()
    expect(node(".messages")).to_contain_text("global topic")
    expect(node(".messages")).not_to_contain_text("First part")
    click("#toggleThreads")
    fill("#threadQuery", "stream demo")
    expect(previous).to_be_hidden()
    node("[data-chat]").filter(has_text="stream demo").click()
    expect(node(".answer")).to_contain_text("and second part")
    expect(node(".approach")).to_contain_text("Compare both sources")
    chat_id = page.locator("#assistantPanel").get_attribute("data-current-chat")
    page.goto("http://127.0.0.1:" + os.environ["SERVER_PORT"] + "/?chat=" + chat_id, wait_until="domcontentloaded")
    expect(node(".answer strong")).to_have_text("First part")
    click("#workspace #newFolder")
    expect(node("#folderName")).to_be_visible()
    click("dialog form button")
    expect(node("dialog")).to_be_hidden()
    fill("#question", "stop demo")
    click("#send")
    expect(node("#liveStage")).to_be_visible()
    click("#stopReply")
    expect(node(".messages")).to_contain_text("已取消")
    expect(node(".answer")).to_have_count(1)
    click("#closeAssistant")
    expect(node("#catalogTitle")).to_be_visible()
    click("#sidebar-settings")
    click("#newModel")
    fill("#endpoint", os.environ["MODEL_BASE_URL"])
    fill("#modelName", "vision")
    fill("#key", uuid.uuid4().hex)
    click("#primary")
    click("#addModel")
    expect(node(".setting-section").nth(1)).to_contain_text("vision")
    click('#workspace [data-folder="0"]')
    click("#items .title:has-text('local.pdf')")
    # Hold one request while the user pauses. Only the current page may finish.
    pending = []
    route = "**/api/read/*/translate"
    page.route(route, lambda intercepted: pending.append(intercepted))
    click("#fullEntry")
    expect(node("#full")).to_have_text("暂停翻译")
    click("#full")
    expect(node("#fullEntry")).to_be_disabled()
    assert len(pending) == 1
    pending[0].continue_()
    expect(node("#progress")).to_have_text("已暂停 1 / 4")
    expect(node("#fullEntry")).to_have_text("继续全文翻译")
    assert len(pending) == 1
    page.unroute(route)
    click("#fullEntry")
    expect(node("#progress")).to_have_text("完成 4 / 4")
    expect(node("#translations details")).to_have_count(5)
    page.reload(wait_until="domcontentloaded")
    click("#railtranslations")
    expect(node("#progress")).to_have_text("完成 4 / 4")
    expect(node("#fullEntry")).to_have_text("查看译文")
    count = node("#translations details").count()
    click("#full")
    expect(node("#full")).to_be_enabled()
    expect(node("#translations details")).to_have_count(count)
    click("#cropPage")
    expect(node("#explainRegion")).to_be_enabled()
    check_picker("#pages")
    page.select_option("#pages", "2")
    img = node("#visual img").bounding_box()
    page.mouse.move(img["x"] + 15, img["y"] + 15)
    page.mouse.down()
    page.mouse.move(img["x"] + img["width"] * 0.8, img["y"] + img["height"] * 0.35)
    page.mouse.up()
    click("#explainRegion")
    click("#send")
    expect(node(".answer")).to_contain_text("mock vision")
    expect(node("dialog")).to_be_hidden()
    click("#closeAssistant")
    click("#backLib")
    click("#sidebar-blog")
    # integration.py publishes a long post in the same isolated database.
    post = node(".post").filter(has_text="release notes")
    expect(post).to_contain_text("阅读体验更新")
    expect(post).not_to_contain_text("end of post")
    expect(node("#composePost")).to_have_count(0)
    post.locator("a").click()
    expect(node(".post-detail")).to_contain_text("end of post")
    assert page.url.split("?blog=")[-1].isdigit()
    page.reload(wait_until="domcontentloaded")
    expect(node(".post-detail h1")).to_have_text("release notes")
    expect(node(".post-detail")).to_contain_text("end of post")
    click(".post-detail a")
    expect(post).to_be_visible()
    click('#workspace [data-folder="0"]')
    expect(node(".pick")).to_have_count(2)
    click("#displayMenu summary")
    click("#grid")
    for width in (1440, 390):
        page.set_viewport_size({"width": width, "height": 900})
        check_layout()
        for row in node(".cards .paper-row:not(.headings)").all():
            title = row.locator(".title").bounding_box()
            for selector in (".pick", "summary"):
                rect = row.locator(selector).bounding_box()
                assert abs(rect["y"] + rect["height"] / 2 - title["y"] - 11) < 5
    page.set_viewport_size({"width": 1440, "height": 900})
    click("#displayMenu summary")
    click("#list")
    click("#sortMenu summary")
    click('#sortMenu button[value="old"]')
    expect(node("#sortLabel")).to_have_text("最早添加")
    expect(node("#sortMenu .segment")).to_be_hidden()
    expect(node("#items .title").last).to_have_text("local.pdf")
    click("#sortMenu summary")
    click('#sortMenu button[value="new"]')
    expect(node("#items .title").first).to_have_text("local.pdf")
    for box in node(".pick").all():
        box.check()
    folder = node('#workspace [data-folder][aria-label="Reading / Nested"]')
    node("[data-drag-item]").first.drag_to(folder)
    expect(node("#notice")).to_contain_text("已放入文件夹")
    folder.click()
    expect(node(".pick")).to_have_count(2)
    for box in node(".pick").all():
        box.check()
    click("#filePicked")
    check_picker("#batchFolder")
    page.select_option("#batchFolder", label="Another top-level folder")
    click("#confirmFolderBatch")
    expect(node("dialog")).to_be_hidden()
    click('#workspace [aria-label="Another top-level folder"]')
    expect(node(".pick")).to_have_count(2)
    for box in node(".pick").all():
        box.check()
    click("#trashPicked")
    click("#confirmMoveTrash")
    expect(node("#items .pick")).to_have_count(0)
    click('#workspace [aria-label="最近删除"]')
    expect(node(".trash-row")).to_have_count(2)
    page.set_viewport_size({"width": 320, "height": 700})
    check_layout()
    node('[id^="restoreItem"]').first.click()
    expect(node(".trash-row")).to_have_count(1)
    page.set_viewport_size({"width": 1440, "height": 900})
    click("#emptyTrash")
    click("#confirmTrash")
    expect(node(".trash-row")).to_have_count(0)
    click('#workspace [data-folder="0"]')
    expect(node(".pick")).to_have_count(1)
    click("#sidebar-logout")
    expect(node("#signin")).to_be_visible()
    assert not errors, errors
    print("Browser acceptance passed")


if __name__ == "__main__":
    with sync_playwright() as pw:
        browser = pw.chromium.launch(channel=os.getenv("PAPERREADER_BROWSER", "chrome"), headless=True)
        run(browser)
        browser.close()
