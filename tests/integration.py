"""Only for the throwaway MySQL instance and fake endpoint described in README."""

import concurrent.futures
import json
import os
import subprocess
import time
import uuid
from pathlib import Path

import requests
from browser import sample

URL = "http://127.0.0.1:" + os.environ["SERVER_PORT"] + "/api/"
BASE = "http://127.0.0.1:" + os.environ["STUB_PORT"]
assert os.environ["MODEL_BASE_URL"] == BASE
assert os.environ["DB_URL"].startswith(
    "jdbc:mysql://127.0.0.1:" + os.environ["TEST_MYSQL_PORT"] + "/reader?"
)
assert os.environ["PAPERREADER_TEST"] == "isolated"


def sql(q):
    return subprocess.check_output(
        [
            "mysql",
            "--no-defaults",
            "--protocol=tcp",
            "-h127.0.0.1",
            "-P" + os.environ["TEST_MYSQL_PORT"],
            "-u",
            os.environ["DB_USER"],
            "-BN",
            "reader",
            "-e",
            q,
        ],
        env=dict(os.environ, MYSQL_PWD=os.environ["DB_PASSWORD"]),
        text=True,
    ).strip()


def call(s, path, data=None, method=None, deny=False, **kw):
    r = s.request(
        method or ("POST" if data is not None or kw else "GET"),
        URL + path,
        json=data,
        timeout=480 if path == "import" else 120,
        **kw,
    )
    if deny:
        assert r.status_code in (400, 401, 403, 404, 409), (path, r.status_code)
        return
    assert r.ok, (path, r.status_code, r.text[:180])
    return r.json() if r.content else None


def account():
    s = requests.Session()
    s.headers["X-Reader"] = "1"
    name = uuid.uuid4().hex
    call(s, "register", {"username": name, "password": uuid.uuid4().hex})
    return s, int(sql(f"select id from account where username='{name}'"))


def wait(chat, status):
    for _ in range(100):
        result = call(a, f"chats/{chat}")
        state = result["runs"][-1]["status"]
        if state != "RUNNING":
            assert state == status, (status, result["tasks"])
            return result
        time.sleep(0.15)
    raise AssertionError("task stuck")


def add(model, primary=False):
    return call(
        a, "models", {"model": model, "endpoint": BASE, "key": key, "primary": primary}
    )


def upload(s):
    return call(
        s, "upload", files={"file": ("private.pdf", sample(), "application/pdf")}
    )


def ask(**kwargs):
    return call(a, "ask", dict(question="explain why and give sources", **kwargs))


def cleared(path):
    for _ in range(50):
        if not path.exists():
            return
        time.sleep(0.2)
    raise AssertionError("storage cleanup")


a, uid = account()
b, other = account()
call(requests.Session(), "library", deny=True)
ref = "2402.08954v1"
with concurrent.futures.ThreadPoolExecutor() as pool:
    first, second = pool.map(lambda s: call(s, "import", {"input": ref}), [a, b])
assert call(a, "import", {"input": ref}) == first
assert (
    sql("select count(*) from source where native_id='2402.08954' and version='v1'")
    == "1"
)
paper = call(a, f"read/{first}")["paper"]["paper"]
assert (
    sql(f"select count(*) from item where uid in ({uid},{other}) and paper={paper}")
    == "2"
)
# The format poll is read-only and requires the caller's own item, even for public papers.
opened = sql(f"select opened from item where id={first}")
state = call(a, f"read/{first}/formats")
assert state["ref"] == ref and state["formats"]
assert sql(f"select opened from item where id={first}") == opened
call(b, f"read/{first}/formats", deny=True)
v1, v3 = [call(a, "import", {"input": "2512.24601v" + str(v)}) for v in (1, 3)]
assert (
    v1 != v3
    and sql(f"select count(distinct paper) from item where id in ({v1},{v3})") == "2"
)
catalog = call(b, "library?query=2512.24601")
assert "shared" not in catalog and len(catalog["items"]) == 2
assert all(hit["id"] is None for hit in catalog["items"])
assert len(call(b, "library?query=2402.08954")["items"]) == 1
assert len(call(b, "library")["items"]) == 1
print("version identity and unified search passed")
direct = "https://www.w3.org/WAI/ER/tests/xhtml/testfiles/resources/pdf/dummy.pdf"
remote = call(a, "import", {"input": direct})
assert call(a, "import", {"input": direct}) == remote
assert call(a, f"read/{remote}")["formats"] == ["PDF"]
call(a, "import", {"input": "https://example.org/not-allowed.pdf"}, deny=True)
call(a, f"items/{remote}", method="DELETE")
private = upload(a)
path = Path(os.environ["STORAGE"]) / sql(
    f"select storage_key from personal where uid={uid}"
)
assert path.is_file()
call(b, f"read/{private}/pdf", deny=True)
call(b, f"read/{private}/formats", deny=True)
assert call(a, f"read/{private}/formats") == {
    "ref": "",
    "pending": False,
    "formats": ["PDF"],
}
call(a, f"read/{private}/pdf?hash=expired", deny=True)
assert len(call(a, "library?query=private.pdf")["items"]) == 1
assert not call(b, "library?query=private.pdf")["items"]
call(b, "ask", {"goal": "CHAT", "items": [private], "question": "read"}, deny=True)
call(a, "category", {"type": "folder", "name": "root"})
root = call(a, "library")["folders"][0]["id"]
call(a, "category", {"type": "folder", "name": "child", "parent": root})
child = max(f["id"] for f in call(a, "library")["folders"])
call(
    a,
    "category",
    {"type": "folder", "id": root, "parent": child, "name": "root"},
    deny=True,
)
call(b, "category", {"type": "folder", "id": root, "item": second}, deny=True)
for label, item in [("theory", first), ("practice", private)]:
    call(a, "category", {"type": "tag", "name": label, "item": item})
tag1, tag2 = [r["id"] for r in call(a, "library")["tags"]]
assert {r["id"] for r in call(a, f"library?tag={tag1}&tag={tag2}")["items"]} == {
    first,
    private,
}
assert len(call(a, f"library?tag={tag1}")["items"]) == 1
assert not call(b, f"library?tag={tag1}&discover=true")["items"]
call(b, "category", {"type": "tag", "name": "denied", "item": private}, deny=True)
assert not call(b, "library")["tags"]
key = uuid.uuid4().hex
fail, slow, once = add("fail"), add("slow"), add("once")
m1, m2 = add("first", True), add("second", True)
data = call(a, "models")
assert sum(m["is_default"] for m in data["configs"]) == 1
assert key not in str(data) and key not in sql(
    f"select secret from model_config where uid={uid}"
)
assert not call(b, "models")["configs"]
call(b, f"models/{m2}/default", {}, deny=True)
call(b, "ask", {"model": m2, "goal": "CHAT", "question": "hi"}, deny=True)
call(
    a,
    "models",
    {"endpoint": "http://127.0.0.1:1", "key": key, "model": "bad"},
    deny=True,
)
doc = call(a, f"read/{private}")["view"]
anchor = {
    "fmt": "PDF",
    "hash": doc["hash"],
    "block": 0,
    "start": 0,
    "last": 0,
    "end": 4,
    "quote": "page",
}
call(
    a,
    f"read/{private}/translate",
    {"scope": "FULL_PAPER", "anchor": anchor, "model": m1},
    deny=True,
)
for model, status in [(m1, "DONE"), (fail, "FAILED")]:
    t = call(
        a,
        f"read/{private}/translate",
        {"scope": "SELECTION", "anchor": anchor, "model": model},
    )
    assert t["status"] == status
assert call(a, f"read/{private}")["translations"][0]["result"] == "mock first"
chat = ask(goal="ANALYZE", items=[first, private])
ordinary = call(a, f"chats/{chat}")
assert not {"runs", "tasks", "files"}.intersection(ordinary)
message = ordinary["messages"][0]["id"]
run = int(
    sql(
        f"select r.id from agent_run r join agent_task t on r.task=t.id where t.conversation={chat}"
    )
)
sql(f"insert into user_role values({uid},'ADMIN'),({other},'ADMIN')")
result = wait(chat, "DONE")
assert result["files"]
call(b, f"files/{run}/context.json", deny=True)
call(b, f"chats/{chat}/messages/{message}/revoke", {}, deny=True)
call(b, f"chats/{chat}/messages/{message}/stream", deny=True)
sql(f"delete from user_role where uid in ({uid},{other}) and role_name='ADMIN'")
call(a, f"files/{run}/context.json", deny=True)
assert not {"runs", "tasks", "files"}.intersection(call(a, f"chats/{chat}"))
sql(f"insert into user_role values({uid},'ADMIN')")
assert result["messages"][-1]["body"].startswith("mock second")
run = result["runs"][-1]["id"]
assert {r["item"] for r in result["refs"]} == {first, private}
call(b, f"chats/{chat}", deny=True)
call(b, f"files/{run}/context.json", deny=True)
context = call(a, f"files/{run}/context.json")
assert key not in str(context) and len(json.loads(context["user"])["sources"]) == 2
sql(f"delete from user_role where uid={uid} and role_name='ADMIN'")
call(a, f"chats/{chat}/messages/{message}/revoke", {})
assert call(a, f"chats/{chat}")["messages"][0]["revoked"]
sql(f"insert into user_role values({uid},'ADMIN')")
continued = wait(ask(goal="CHAT", chat=chat), "DONE")
followup = call(a, "files/{}/context.json".format(continued["runs"][-1]["id"]))
assert json.loads(followup["user"])["dialogue"] == []
assert json.loads(followup["user"])["sources"] == []
rec = wait(ask(goal="RECOMMEND", library=True, model=m1), "DONE")
assert {r["item"] for r in rec["refs"]} == {first, private, v1, v3}
assert rec["messages"][-1]["body"].startswith("mock first")
print("personal isolation, BYOK, translation, analysis and recommendation scope passed")
retry = ask(goal="CHAT", model=once)
task = wait(retry, "FAILED")["tasks"][0]["id"]
call(a, f"tasks/{task}/retry", {})
assert [r["attempt"] for r in wait(retry, "DONE")["runs"]] == [1, 2]
timeout = ask(goal="CHAT", items=[private], model=slow)
failed = wait(timeout, "FAILED")
rid = failed["runs"][0]["id"]
assert {"run_id": rid, "kind": "error.json"} in failed["files"]
assert call(a, f"files/{rid}/error.json")["error"] == "TIMEOUT"
task = failed["tasks"][0]["id"]
call(a, f"tasks/{task}/revoke", {})
call(a, f"tasks/{task}/retry", {}, deny=True)
cancel = ask(goal="CHAT", model=slow)
task = call(a, f"chats/{cancel}")["tasks"][0]["id"]
call(a, f"tasks/{task}/cancel", {})
wait(cancel, "CANCELLED")
call(a, f"items/{private}", method="DELETE")
assert path.is_file()
call(a, f"read/{private}", deny=True)
assert private in [item["id"] for item in call(a, "items/trash")]
assert private not in [item["id"] for item in call(b, "items/trash")]
call(b, "items/trash", {"item": private, "restore": True}, deny=True)
retained = call(a, f"chats/{chat}")
assert len(retained["messages"]) == 4 and any(
    r["item"] is None for r in retained["refs"]
)
call(a, f"files/{run}/context.json", deny=True)
call(a, "items/trash", {"item": private, "restore": True})
assert call(a, f"read/{private}")["paper"]["id"] == private
call(a, f"items/{private}", method="DELETE")
sql(f"update item set deleted_at=now()-interval 31 day where id={private}")
assert private not in [item["id"] for item in call(a, "items/trash")]
call(a, "items/trash", {"item": private, "restore": True}, deny=True)
assert sql(f"select count(*) from item where id={private}") == "1"
call(a, f"items/{first}", method="DELETE")
assert call(b, f"read/{second}")["paper"]["paper"] == paper
print("retry, cancellation, timeout, revocation and cleanup passed")
target = int(sql(f"select paper from item where id={v3}"))
assert sql(f"select count(*) from item where paper={target} and uid!={uid}") == "0", (
    "use an isolated clean database"
)
sql(f"delete from user_role where uid={uid} and role_name='ADMIN'")
action = f"admin/{target}"
call(a, action + "/preview", {}, deny=True)
sql(f"insert into user_role values({uid},'ADMIN')")
call(
    a,
    action,
    data=None,
    method="POST",
    params={"action": "DELETE", "reason": "no preview"},
    deny=True,
)
call(a, action, params={"action": "DISABLE", "reason": "test withdrawal"})
call(a, f"read/{v3}", deny=True)
call(a, f"read/{v3}/formats", deny=True)
call(a, action, params={"action": "ENABLE", "reason": "test recovery"})
call(
    a,
    action,
    params={"action": "REPLACE", "reason": "synthetic test only"},
    files={"file": ("new.pdf", sample(), "application/pdf")},
)
call(
    a,
    action,
    params={"action": "EDIT", "title": "New title", "reason": "test metadata"},
)
assert call(a, f"read/{v3}?fmt=PDF")["paper"]["title"] == "New title"
call(b, "blog", {"title": "not allowed", "body": "test"}, deny=True)
body = "阅读体验更新 " * 100 + "end of post"
call(a, "blog", {"title": "release notes", "body": body})
post = call(b, "blog")[0]
assert "body" not in post and post["truncated"] and post["excerpt"] == body[:140]
assert call(b, f"blog/{post['id']}")["body"] == body
member = call(b, "me")["profile"]["username"]
for enabled in (True, False):
    call(a, "admin/roles", {"username": member, "admin": enabled, "reason": "test"})
    assert call(b, "me")["admin"] == enabled
preview = call(a, action + "/preview", {})
assert preview["impact"]["items"] == 1
call(
    a,
    action,
    params={"action": "DELETE", "reason": "isolated test", "token": preview["token"]},
)
assert not sql(f"select id from paper where id={target}")
assert call(a, "admin/audit")["events"][0]["target"] == target
assert (
    sql(
        f"select count(*) from import_task where uid={uid} and input='2512.24601v3' and paper is null and source is null"
    )
    == "1"
)
print("admin audit and deletion passed")
