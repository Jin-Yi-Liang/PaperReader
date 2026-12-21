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
        c.drawString(20, 750, f"page {i} repeated text and repeated text")
        for j in range(26):
            c.drawString(20, 710 - j * 24, f"Line {j} sample")
        c.showPage()
    c.save()
    return out.getvalue()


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
    name = "ui" + uuid.uuid4().hex[:10]
    expect(node("#arc-stage")).to_be_visible()
    assert page.evaluate(
        "document.querySelector('#showcase').getBoundingClientRect().bottom === innerHeight"
    )
    expect(node("#arc-hint")).to_have_count(0)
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
            && sourceOffset(root, math, 0, false) === start && sourceOffset(root, math, 0, true) === end
    }""")
    page.press("#arc-stage", "ArrowRight")
    click("#signup")
    expect(node("#signin")).to_have_text("注册并登录")
    fill("#username", name)
    fill("#password", uuid.uuid4().hex)
    click("#signin")
    expect(node("#catalogTitle")).to_have_text("最近阅读")
    expect(node("#count")).to_have_text("0 篇")
    expect(node("#catalogSearchBar")).to_be_hidden()
    click("#libraryMore summary")
    click("#discover")
    expect(node("#filterMenu")).to_be_hidden()
    page.keyboard.press("/")
    expect(node("#search")).to_be_focused()
    fill("#search", "2402.08954")
    expect(node("#items .title")).to_have_count(1)
    page.press("#search", "Escape")
    expect(node("#catalogSearchBar")).to_be_hidden()
    click("#libraryMore summary")
    click("#grid")
    expect(node("#items")).to_have_class("cards")
    click("#libraryMore summary")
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
    expect(node("#toc")).to_be_visible()
    item = page.url.split("read=")[1].split("&")[0]
    click("#analyze")
    expect(node("#scopeCount")).to_have_text("1 篇")
    assert not node("#scope").evaluate("e=>e.open")
    assert node(".scope:checked").input_value() == item
    assert "研究问题" in node("#question").input_value()
    click("dialog form button")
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
    expect(node("#toc")).to_be_visible()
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
    click("#closePane")
    select_repeat()
    click("#ask")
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
    click("dialog form button")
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
    expect(node("#pin2")).to_contain_text("What is selected?")
    click("#pin2")
    expect(node("dialog.floating")).to_be_visible()
    expect(node(".answer")).to_have_count(1)
    check_markdown()
    expect(node(".runs, a[href^='/api/files/']")).to_have_count(0)
    box = node(".modal-head").bounding_box()
    page.mouse.move(box["x"] + 30, box["y"] + 20)
    page.mouse.down()
    page.mouse.move(box["x"] - 40, box["y"] + 20)
    page.mouse.up()
    assert node(".modal-head").bounding_box()["x"] < box["x"]
    expect(node("#connector")).to_be_visible()
    fill("#question", "continue")
    click("#send")
    expect(node(".answer")).to_have_count(2)
    click("dialog form button")
    click("#readerChat")
    assert not node("#scope").evaluate("e=>e.open")
    expect(node(".scope:checked")).to_have_count(0)
    fill("#question", "global topic")
    click("#send")
    expect(node(".answer")).to_have_count(1)
    check_markdown()
    click("dialog form button")
    click("#backLib")
    expect(node("#items .title").first).to_have_text("local.pdf")
    click("#open" + item)
    expect(node("#HTML")).to_be_visible()
    click("#readerChat")
    expect(node("dialog section")).to_contain_text("global topic")
    click("dialog form button")
    click("#railtranslations")
    expect(node("#mode")).to_be_hidden()
    click("#para0")
    expect(node("#translationPreview")).to_be_visible()
    click("#replaceHere")
    expect(node("#text0")).to_be_hidden()
    page.select_option("#mode", "APPEND")
    expect(node("#text0")).to_be_visible()
    page.evaluate("""() => {
      const a=document.querySelector('#text0').firstChild,b=document.querySelector('#text1').firstChild
      getSelection().setBaseAndExtent(a,1,b,5)
      a.parentElement.dispatchEvent(new MouseEvent('mouseup',{bubbles:true}))
    }""")
    click("#translate")
    expect(node("#translations details")).to_have_count(2)
    click("#closePreview")
    click("#notesTab")
    click("#note")
    fill("#nt", "A note")
    fill("#nb", "Notebook text")
    click("#saveNote")
    expect(node("#notes")).to_contain_text("A note")
    click("#backLib")
    click("#sidebar-chat")
    expect(node('main[data-page="chat"]')).to_be_visible()
    expect(node(".messages")).to_contain_text("global topic")
    click("#backHome")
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
    click("#railtranslations")
    click("#full")
    expect(node("#progress")).to_have_text("完成 4 / 4")
    page.reload(wait_until="domcontentloaded")
    click("#railtranslations")
    expect(node("#progress")).to_have_text("完成 4 / 4")
    count = node("#translations details").count()
    click("#full")
    expect(node("#full")).to_be_enabled()
    expect(node("#translations details")).to_have_count(count)
    click("#cropPage")
    expect(node("#explainRegion")).to_be_enabled()
    page.select_option("#pages", "2")
    img = node("#visual img").bounding_box()
    page.mouse.move(img["x"] + 15, img["y"] + 15)
    page.mouse.down()
    page.mouse.move(img["x"] + img["width"] * 0.8, img["y"] + img["height"] * 0.35)
    page.mouse.up()
    click("#explainRegion")
    click("#send")
    expect(node(".answer")).to_contain_text("mock vision")
    click("dialog form button")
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
    click("#sidebar-logout")
    expect(node("#signin")).to_be_visible()
    assert not errors, errors
    print("Chrome acceptance passed")


if __name__ == "__main__":
    with sync_playwright() as pw:
        chrome = pw.chromium.launch(channel="chrome", headless=True)
        run(chrome)
        chrome.close()
