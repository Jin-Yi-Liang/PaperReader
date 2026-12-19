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
    page.press("#arc-stage", "ArrowRight")
    fill("#username", name)
    fill("#password", uuid.uuid4().hex)
    click("#signup")
    click("#bring")
    fill("#source", "https://arxiv.org/abs/2402.08954v1")
    click("#import")
    expect(node("#HTML")).to_be_visible(timeout=80000)
    item = page.url.split("read=")[1].split("&")[0]
    page.evaluate("document.querySelector('#block12').scrollIntoView()")
    page.wait_for_timeout(650)
    pos = page.evaluate("getPosition()")
    assert pos["block"] > 5
    click("#PDF")
    expect(node("#pdf1")).to_be_attached()
    page.evaluate("document.querySelector('#block1').scrollIntoView()")
    page.wait_for_timeout(650)
    pdf_pos = page.evaluate("getPosition()")
    click("#HTML")
    expect(node("#toc")).to_be_visible()
    expect(node("#HTML")).to_have_class("active")
    assert abs(page.evaluate("getPosition().block") - pos["block"]) <= 1
    click("#PDF")
    expect(node("#PDF")).to_have_class("active")
    assert page.evaluate("getPosition().block") == pdf_pos["block"]
    click("#library")
    click("#organize")
    for kind, label in [("folder", "Reading"), ("tag", "NLU")]:
        click("#" + kind + "new")
        fill("#name", label)
        click("#save")
        expect(node("dialog section")).to_contain_text(label)
    click("dialog form button")
    click(".popup summary")
    click("#sort" + item)
    click("[data-link=folder]")
    expect(node("[data-link=folder]")).to_be_checked()
    click("[data-link=tag]")
    expect(node("#tag option")).to_have_count(2)
    expect(node("#items")).to_contain_text("NLU")
    click("dialog form button")
    page.select_option("#folder", label="Reading")
    page.select_option("#tag", label="NLU")
    expect(node(".pick")).to_have_count(1)
    click("#bring")
    page.set_input_files(
        "#upload",
        {"name": "local.pdf", "mimeType": "application/pdf", "buffer": sample()},
    )
    expect(node("#pdf0")).to_be_attached()
    expect(node("#HTML")).to_have_count(0)
    click("#pdf0")
    expect(node("iframe")).to_have_attribute(
        "src", r"/api/read/" + page.url.split("read=")[1].split("&")[0] + "/pdf#page=1"
    )
    click("dialog form button")
    page.evaluate("""() => {
      let n=document.querySelector('#text0').firstChild
      let i=n.data.lastIndexOf('repeated text')
      getSelection().setBaseAndExtent(n,i,n,i+13)
      n.parentElement.dispatchEvent(new MouseEvent('mouseup',{bubbles:true}))
    }""")
    expect(node("#tools")).to_be_visible()
    assert page.evaluate("selection.quote") == "repeated text"
    click("#highlight")
    expect(node("#unmark0")).to_be_visible()
    click("#comment")
    fill("#remark", "checked comment")
    click("#saveRemark")
    expect(node("#history")).to_contain_text("checked comment")
    click("#translate")
    expect(node("#translations")).to_contain_text("mock test")
    click("#ask")
    fill("#question", "What is selected?")
    click("#send")
    expect(node(".answer")).to_contain_text("mock test")
    click("dialog form button")
    page.reload(wait_until="domcontentloaded")
    expect(node("#history")).to_contain_text("checked comment")
    click("#jump2")
    assert page.evaluate("[...CSS.highlights.get('focus')][0].startOffset") == len(
        "page 0 repeated text and "
    )
    click("#pin2")
    expect(node("dialog.floating")).to_be_visible()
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
    click("#chat")
    fill("#question", "global topic")
    click("#send")
    expect(node(".answer")).to_have_count(1)
    click("dialog form button")
    click("#library")
    expect(node("#items .title").first).to_have_text("local.pdf")
    click("#open" + item)
    expect(node("#HTML")).to_be_visible()
    click("#chat")
    expect(node("dialog section")).to_contain_text("global topic")
    click("dialog form button")
    click("#translationsTab")
    page.select_option("#mode", "REPLACE")
    click("#para0")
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
    click("#notesTab")
    click("#note")
    fill("#nt", "A note")
    fill("#nb", "Notebook text")
    click("#saveNote")
    expect(node("#notes")).to_contain_text("A note")
    click("#settings")
    click("#newModel")
    fill("#endpoint", os.environ["MODEL_BASE_URL"])
    fill("#modelName", "vision")
    fill("#key", uuid.uuid4().hex)
    click("#primary")
    click("#addModel")
    expect(node(".setting-section").nth(1)).to_contain_text("vision")
    click("#recent")
    click("#items .title:has-text('local.pdf')")
    click("#translationsTab")
    click("#full")
    expect(node("#progress")).to_have_text("完成 4 / 4")
    page.reload(wait_until="domcontentloaded")
    click("#translationsTab")
    expect(node("#progress")).to_have_text("完成 4 / 4")
    count = node("#translations details").count()
    click("#full")
    expect(node("#full")).to_be_enabled()
    expect(node("#translations details")).to_have_count(count)
    click("#visual0x0")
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
    click("#logout")
    expect(node("#signin")).to_be_visible()
    assert not errors, errors
    print("Chrome acceptance passed")


if __name__ == "__main__":
    with sync_playwright() as pw:
        chrome = pw.chromium.launch(channel="chrome", headless=True)
        run(chrome)
        chrome.close()
