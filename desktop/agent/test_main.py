import ctypes
from types import SimpleNamespace

import pytest
from fastapi.testclient import TestClient

import main

TOKEN = "t" * 64


def client():
    # The agent only answers requests addressed to 127.0.0.1/localhost.
    return TestClient(main.app, base_url="http://127.0.0.1:8765")


def auth():
    return {"X-Jarvis-Token": TOKEN}


@pytest.fixture
def configured(monkeypatch):
    monkeypatch.setattr(main, "TOKEN", TOKEN)
    return TOKEN


def test_status_does_not_expose_screen_content():
    response = client().get("/status")
    assert response.status_code == 200
    data = response.json()
    assert data["name"] == "JARVIS Desktop Control"
    assert data["scope"] == "local computer only"


def test_screen_requires_authentication_when_token_is_not_configured():
    old_token = main.TOKEN
    try:
        main.TOKEN = ""
        response = client().get("/screen")
        assert response.status_code == 503
    finally:
        main.TOKEN = old_token


def test_mouse_actions_require_authentication():
    old_token = main.TOKEN
    try:
        main.TOKEN = ""
        response = client().post(
            "/click", json={"x": 20, "y": 20, "button": "left"}
        )
        assert response.status_code == 503
    finally:
        main.TOKEN = old_token


def interface_source():
    """The dashboard page plus every script it loads from /ui/js."""
    texts = [client().get("/").text]
    for script in sorted((main.UI_DIR / "js").glob("*.js")):
        response = client().get("/ui/js/" + script.name)
        assert response.status_code == 200
        texts.append(response.text)
    return "\n".join(texts)


def test_dashboard_is_served():
    response = client().get("/")
    assert response.status_code == 200
    html = response.text
    assert "JARVIS" in html
    assert '<script type="module" src="/ui/js/app.js">' in html
    # The page has no inline script: the CSP blocks inline code.
    assert html.count("<script") == 1
    for state in ["STANDBY", "LISTENING", "THINKING", "SPEAKING", "EXECUTING", "ALERT"]:
        assert state in html
    assert "NÃO DISPONÍVEL" in html  # voice transcription is labelled as unavailable


def test_interface_keeps_every_function():
    source = interface_source()
    for route in ["/session", "/screen", "/click", "/move", "/type", "/hotkey", "/scroll",
                  "/open-app", "/open-url", "/list-dir", "/open-item", "/shutdown", "/telemetry"]:
        assert "'" + route + "'" in source, route


def test_interface_does_not_show_a_token_example():
    html = client().get("/").text
    field = html[html.index('id="token"'):]
    field = field[:field.index(">")]
    assert "placeholder" not in field
    assert "value=" not in field
    assert "1234" not in html


def test_scroll_requires_authentication():
    old_token = main.TOKEN
    try:
        main.TOKEN = ""
        response = client().post("/scroll", json={"clicks": 5})
        assert response.status_code == 503
    finally:
        main.TOKEN = old_token


def test_open_app_requires_authentication():
    old_token = main.TOKEN
    try:
        main.TOKEN = ""
        response = client().post("/open-app", json={"app": "notepad"})
        assert response.status_code == 503
    finally:
        main.TOKEN = old_token


def test_open_app_uses_allowlisted_command(monkeypatch):
    old_token = main.TOKEN
    calls = []
    try:
        main.TOKEN = "test-token"
        monkeypatch.setattr(main.subprocess, "Popen", lambda command, shell: calls.append((command, shell)))
        response = client().post(
            "/open-app",
            headers={"X-Jarvis-Token": "test-token"},
            json={"app": "notepad"},
        )
        assert response.status_code == 200
        assert calls == [(["notepad.exe"], False)]
    finally:
        main.TOKEN = old_token


def test_open_url_rejects_non_http_schemes():
    old_token = main.TOKEN
    try:
        main.TOKEN = "test-token"
        response = client().post(
            "/open-url",
            headers={"X-Jarvis-Token": "test-token"},
            json={"url": "file:///C:/Windows/win.ini"},
        )
        assert response.status_code == 422
    finally:
        main.TOKEN = old_token


def test_open_url_uses_default_browser(monkeypatch):
    old_token = main.TOKEN
    calls = []
    try:
        main.TOKEN = "test-token"
        monkeypatch.setattr(main.webbrowser, "open", lambda url, new, autoraise: calls.append(url) or True)
        response = client().post(
            "/open-url",
            headers={"X-Jarvis-Token": "test-token"},
            json={"url": "https://example.com"},
        )
        assert response.status_code == 200
        assert calls == ["https://example.com"]
    finally:
        main.TOKEN = old_token


def test_list_dir_rejects_path_outside_home(monkeypatch, tmp_path):
    old_token = main.TOKEN
    try:
        main.TOKEN = "test-token"
        monkeypatch.setattr(main.Path, "home", lambda: tmp_path)
        response = client().post(
            "/list-dir",
            headers={"X-Jarvis-Token": "test-token"},
            json={"path": "../"},
        )
        assert response.status_code == 403
    finally:
        main.TOKEN = old_token


def test_list_dir_returns_entries_inside_home(monkeypatch, tmp_path):
    old_token = main.TOKEN
    try:
        main.TOKEN = "test-token"
        (tmp_path / "Documents").mkdir()
        (tmp_path / "notes.txt").write_text("private content is not returned")
        monkeypatch.setattr(main.Path, "home", lambda: tmp_path)
        response = client().post(
            "/list-dir",
            headers={"X-Jarvis-Token": "test-token"},
            json={"path": "."},
        )
        assert response.status_code == 200
        data = response.json()
        kinds = {entry["name"]: entry["kind"] for entry in data["entries"]}
        assert kinds["Documents"] == "folder"
        assert kinds["notes.txt"] == "file"
        assert "private content" not in response.text
    finally:
        main.TOKEN = old_token


def test_open_item_blocks_executable_extensions(monkeypatch, tmp_path):
    old_token = main.TOKEN
    try:
        main.TOKEN = "test-token"
        exe = tmp_path / "danger.exe"
        exe.write_text("not executable")
        monkeypatch.setattr(main.Path, "home", lambda: tmp_path)
        response = client().post(
            "/open-item",
            headers={"X-Jarvis-Token": "test-token"},
            json={"path": "danger.exe"},
        )
        assert response.status_code == 415
    finally:
        main.TOKEN = old_token


def test_open_item_opens_allowed_document(monkeypatch, tmp_path):
    old_token = main.TOKEN
    calls = []
    try:
        main.TOKEN = "test-token"
        document = tmp_path / "guide.pdf"
        document.write_text("placeholder")
        monkeypatch.setattr(main.Path, "home", lambda: tmp_path)
        monkeypatch.setattr(main.os, "startfile", lambda path: calls.append(path), raising=False)
        response = client().post(
            "/open-item",
            headers={"X-Jarvis-Token": "test-token"},
            json={"path": "guide.pdf"},
        )
        assert response.status_code == 200
        assert calls == [str(document)]
    finally:
        main.TOKEN = old_token


# ---------------------------------------------------------------------------
# Authentication
# ---------------------------------------------------------------------------
def test_session_accepts_valid_token(configured, monkeypatch):
    monkeypatch.setattr(main.pyautogui, "size", lambda: (1920, 1080))
    response = client().get("/session", headers=auth())
    assert response.status_code == 200
    data = response.json()
    assert data["ok"] is True
    assert data["screen"] == {"width": 1920, "height": 1080}
    assert TOKEN not in response.text


def test_session_rejects_wrong_token(configured):
    response = client().get("/session", headers={"X-Jarvis-Token": "x" * 64})
    assert response.status_code == 401


def test_session_rejects_missing_token(configured):
    assert client().get("/session").status_code == 401


def test_session_rejects_token_prefix(configured):
    response = client().get("/session", headers={"X-Jarvis-Token": TOKEN[:-1]})
    assert response.status_code == 401


def test_every_control_route_requires_token(configured):
    routes = [
        ("get", "/screen", None),
        ("post", "/click", {"x": 1, "y": 1}),
        ("post", "/move", {"x": 1, "y": 1}),
        ("post", "/type", {"text": "abc"}),
        ("post", "/hotkey", {"keys": ["ctrl", "s"]}),
        ("post", "/scroll", {"clicks": 1}),
        ("post", "/open-app", {"app": "notepad"}),
        ("post", "/open-url", {"url": "https://example.com"}),
        ("post", "/list-dir", {"path": "."}),
        ("post", "/open-item", {"path": "a.txt"}),
        ("post", "/shutdown", None),
    ]
    with client() as c:
        for method, path, body in routes:
            response = c.request(method.upper(), path, json=body, headers={"X-Jarvis-Token": "errado"})
            assert response.status_code == 401, path


def test_status_never_exposes_token(configured):
    response = client().get("/status")
    assert response.status_code == 200
    assert TOKEN not in response.text
    assert response.json()["token_configured"] is True


def test_requests_for_other_hosts_are_rejected(configured):
    response = TestClient(main.app, base_url="http://evil.example").get("/status")
    assert response.status_code == 400


def test_server_binds_only_to_loopback():
    assert main.HOST == "127.0.0.1"


def test_run_refuses_to_start_without_token(monkeypatch):
    monkeypatch.setattr(main, "TOKEN", "")
    monkeypatch.setattr(main, "_pause_if_interactive", lambda: None)
    assert main.run() == 2


# ---------------------------------------------------------------------------
# Dashboard
# ---------------------------------------------------------------------------
def test_dashboard_has_security_headers():
    response = client().get("/")
    assert response.headers["cache-control"] == "no-store"
    assert response.headers["x-frame-options"] == "DENY"
    assert "frame-ancestors 'none'" in response.headers["content-security-policy"]


def test_dashboard_never_persists_token():
    source = interface_source()
    # Only the display preferences (theme, company name, behaviour) are saved in the browser.
    assert source.count("localStorage.setItem(") == source.count("localStorage.setItem('jarvis.display'") == 1
    assert "sessionStorage" not in source
    assert "document.cookie" not in source
    assert "indexedDB" not in source


def test_csp_blocks_inline_and_remote_scripts():
    csp = client().get("/").headers["content-security-policy"]
    script = [part for part in csp.split(";") if part.strip().startswith("script-src")][0]
    assert script.strip() == "script-src 'self'"
    assert "connect-src 'self'" in csp
    assert "object-src 'none'" in csp


def test_ui_assets_are_served_with_security_headers():
    for path, media in [("/ui/css/hud.css", "text/css"), ("/ui/js/app.js", "text/javascript"),
                        ("/ui/fonts/rajdhani-500.woff2", "font/woff2")]:
        response = client().get(path)
        assert response.status_code == 200, path
        assert response.headers["content-type"].startswith(media)
        assert response.headers["x-frame-options"] == "DENY"
        assert "content-security-policy" in response.headers


@pytest.mark.parametrize("path", ["/ui/../main.py", "/ui/%2e%2e/main.py", "/ui/js/../../main.py",
                                  "/ui/..%2fmain.py", "/ui/js/missing.js", "/ui/fonts"])
def test_ui_assets_block_traversal_and_missing_files(path):
    assert client().get(path).status_code == 404


def test_ui_assets_block_unknown_extensions(tmp_path, monkeypatch):
    (tmp_path / "secret.py").write_text("x = 1")
    (tmp_path / "ok.css").write_text("a{}")
    monkeypatch.setattr(main, "UI_DIR", tmp_path)
    assert client().get("/ui/secret.py").status_code == 404
    assert client().get("/ui/ok.css").status_code == 200


def test_ui_fonts_ship_with_their_licenses():
    fonts = main.UI_DIR / "fonts"
    for name in ["OFL-Orbitron.txt", "OFL-Rajdhani.txt", "OFL-ShareTechMono.txt"]:
        assert "SIL OPEN FONT LICENSE" in (fonts / name).read_text(encoding="utf-8").upper()


def test_telemetry_requires_authentication(configured):
    assert client().get("/telemetry").status_code == 401
    assert client().get("/telemetry", headers={"X-Jarvis-Token": "x" * 64}).status_code == 401


def test_telemetry_returns_real_readings(configured):
    response = client().get("/telemetry", headers=auth())
    assert response.status_code == 200
    data = response.json()
    assert 0 <= data["cpu"]["percent"] <= 100
    assert isinstance(data["cpu"]["cores"], list)
    assert 0 <= data["memory"]["percent"] <= 100
    assert data["memory"]["total"] > 0
    assert data["network"]["sent"] >= 0 and data["network"]["received"] >= 0
    assert data["uptime"]["agent"] >= 0
    # nothing about screen content, files or the token
    assert TOKEN not in response.text


def test_dashboard_resolves_from_bundle_folder():
    assert main.DASHBOARD_FILE.name == "dashboard.html"
    assert main.DASHBOARD_FILE.exists()


# ---------------------------------------------------------------------------
# Paths outside the user folder
# ---------------------------------------------------------------------------
@pytest.mark.parametrize("path", ["..", "../..", "../../etc", "Documents/../../outside"])
def test_list_dir_blocks_traversal(configured, monkeypatch, tmp_path, path):
    home = tmp_path / "home"
    (home / "Documents").mkdir(parents=True)
    monkeypatch.setattr(main.Path, "home", lambda: home)
    response = client().post("/list-dir", headers=auth(), json={"path": path})
    assert response.status_code == 403


def test_list_dir_blocks_absolute_path(configured, monkeypatch, tmp_path):
    home = tmp_path / "home"
    home.mkdir()
    outside = tmp_path / "outside"
    outside.mkdir()
    monkeypatch.setattr(main.Path, "home", lambda: home)
    response = client().post("/list-dir", headers=auth(), json={"path": str(outside)})
    assert response.status_code == 403


def test_open_item_blocks_path_outside_home(configured, monkeypatch, tmp_path):
    home = tmp_path / "home"
    home.mkdir()
    secret = tmp_path / "secret.txt"
    secret.write_text("x")
    calls = []
    monkeypatch.setattr(main.Path, "home", lambda: home)
    monkeypatch.setattr(main.os, "startfile", lambda *a, **k: calls.append(a), raising=False)
    for path in ["../secret.txt", str(secret)]:
        response = client().post("/open-item", headers=auth(), json={"path": path})
        assert response.status_code == 403
    assert calls == []


@pytest.mark.parametrize("name", ["run.bat", "run.cmd", "run.ps1", "run.vbs", "run.js", "app.lnk", "x.msi", "x.scr"])
def test_open_item_blocks_scripts_and_executables(configured, monkeypatch, tmp_path, name):
    (tmp_path / name).write_text("echo")
    calls = []
    monkeypatch.setattr(main.Path, "home", lambda: tmp_path)
    monkeypatch.setattr(main.os, "startfile", lambda *a, **k: calls.append(a), raising=False)
    response = client().post("/open-item", headers=auth(), json={"path": name})
    assert response.status_code == 415
    assert calls == []


def test_list_dir_reports_parent_and_openable(configured, monkeypatch, tmp_path):
    sub = tmp_path / "Documents"
    sub.mkdir()
    (sub / "plano.docx").write_text("x")
    (sub / "setup.exe").write_text("x")
    monkeypatch.setattr(main.Path, "home", lambda: tmp_path)
    data = client().post("/list-dir", headers=auth(), json={"path": "Documents"}).json()
    assert data["path"] == "Documents"
    assert data["parent"] == "."
    entries = {e["name"]: e for e in data["entries"]}
    assert entries["plano.docx"]["openable"] is True
    assert entries["setup.exe"]["openable"] is False


# ---------------------------------------------------------------------------
# Allowed controls
# ---------------------------------------------------------------------------
def test_double_click_and_right_click(configured, monkeypatch):
    calls = []
    monkeypatch.setattr(main.pyautogui, "size", lambda: (1920, 1080))
    monkeypatch.setattr(main.pyautogui, "click", lambda x, y, clicks, button: calls.append((x, y, clicks, button)))
    c = client()
    assert c.post("/click", headers=auth(), json={"x": 10, "y": 20, "clicks": 2}).status_code == 200
    assert c.post("/click", headers=auth(), json={"x": 10, "y": 20, "button": "right"}).status_code == 200
    assert calls == [(10, 20, 2, "left"), (10, 20, 1, "right")]


def test_click_outside_screen_is_rejected(configured, monkeypatch):
    monkeypatch.setattr(main.pyautogui, "size", lambda: (800, 600))
    monkeypatch.setattr(main.pyautogui, "click", lambda *a, **k: pytest.fail("should not click"))
    response = client().post("/click", headers=auth(), json={"x": 800, "y": 10})
    assert response.status_code == 422


def test_move_uses_pyautogui(configured, monkeypatch):
    calls = []
    monkeypatch.setattr(main.pyautogui, "size", lambda: (1920, 1080))
    monkeypatch.setattr(main.pyautogui, "moveTo", lambda x, y: calls.append((x, y)))
    assert client().post("/move", headers=auth(), json={"x": 5, "y": 6}).status_code == 200
    assert calls == [(5, 6)]


def test_failsafe_returns_clear_error(configured, monkeypatch):
    def boom(*_a, **_k):
        raise main.FailSafeException("corner")
    monkeypatch.setattr(main.pyautogui, "size", lambda: (1920, 1080))
    monkeypatch.setattr(main.pyautogui, "click", boom)
    response = client().post("/click", headers=auth(), json={"x": 5, "y": 6})
    assert response.status_code == 423
    assert "Failsafe" in response.json()["detail"]


def test_failsafe_is_enabled():
    assert main.pyautogui.FAILSAFE is True


def test_hotkey_allowlist(configured, monkeypatch):
    calls = []
    monkeypatch.setattr(main.pyautogui, "hotkey", lambda *keys: calls.append(keys))
    c = client()
    assert c.post("/hotkey", headers=auth(), json={"keys": ["CTRL", "S"]}).status_code == 200
    assert c.post("/hotkey", headers=auth(), json={"keys": ["alt", "f4"]}).status_code == 422
    assert c.post("/hotkey", headers=auth(), json={"keys": ["win", "r"]}).status_code == 422
    assert calls == [("ctrl", "s")]


def test_scroll_limits(configured, monkeypatch):
    calls = []
    monkeypatch.setattr(main.pyautogui, "scroll", lambda clicks: calls.append(clicks))
    c = client()
    assert c.post("/scroll", headers=auth(), json={"clicks": -5}).status_code == 200
    assert c.post("/scroll", headers=auth(), json={"clicks": 500}).status_code == 422
    assert calls == [-5]


def test_type_sends_full_text(configured, monkeypatch):
    calls = []
    monkeypatch.setattr(main, "type_unicode_text", lambda text: calls.append(text))
    response = client().post("/type", headers=auth(), json={"text": "Ação: café às 9h"})
    assert response.status_code == 200
    assert calls == ["Ação: café às 9h"]


def test_unicode_keyboard_events():
    assert main.keyboard_events_for("ç") == [
        (0, ord("ç"), main.KEYEVENTF_UNICODE),
        (0, ord("ç"), main.KEYEVENTF_UNICODE | main.KEYEVENTF_KEYUP),
    ]
    assert main.keyboard_events_for("\n")[0][0] == main.VK_RETURN
    assert main.keyboard_events_for("\t")[0][0] == main.VK_TAB
    assert len(main.keyboard_events_for("😀")) == 4  # surrogate pair: two units, down + up


def test_input_struct_matches_windows_abi():
    expected = 40 if ctypes.sizeof(ctypes.c_void_p) == 8 else 28
    assert ctypes.sizeof(main.INPUT) == expected


@pytest.mark.parametrize("url", ["javascript:alert(1)", "ftp://example.com/x", "C:\\Windows\\notepad.exe", "https://"])
def test_open_url_rejects_unsafe_values(configured, monkeypatch, url):
    monkeypatch.setattr(main.webbrowser, "open", lambda *a, **k: pytest.fail("should not open"))
    response = client().post("/open-url", headers=auth(), json={"url": url})
    assert response.status_code == 422


def test_open_app_rejects_unknown_program(configured, monkeypatch):
    monkeypatch.setattr(main.subprocess, "Popen", lambda *a, **k: pytest.fail("should not run"))
    for app in ["cmd", "powershell", "regedit", "../../cmd"]:
        response = client().post("/open-app", headers=auth(), json={"app": app})
        assert response.status_code == 422


def test_open_office_app_uses_registered_name(configured, monkeypatch):
    calls = []
    monkeypatch.setattr(main.os, "startfile", lambda target, cwd=None: calls.append((target, cwd)), raising=False)
    response = client().post("/open-app", headers=auth(), json={"app": "word"})
    assert response.status_code == 200
    assert calls[0][0] == "winword.exe"
    assert calls[0][1].lower().endswith("system32")


def test_open_office_app_reports_missing_program(configured, monkeypatch):
    def missing(*_a, **_k):
        raise FileNotFoundError("not installed")
    monkeypatch.setattr(main.os, "startfile", missing, raising=False)
    response = client().post("/open-app", headers=auth(), json={"app": "excel"})
    assert response.status_code == 404


# ---------------------------------------------------------------------------
# Shutdown
# ---------------------------------------------------------------------------
def test_shutdown_requires_running_server(configured):
    main.app.state.server = None
    assert client().post("/shutdown", headers=auth()).status_code == 409


def test_shutdown_stops_server(configured):
    fake = SimpleNamespace(should_exit=False)
    main.app.state.server = fake
    try:
        response = client().post("/shutdown", headers=auth())
        assert response.status_code == 200
        assert fake.should_exit is True
    finally:
        main.app.state.server = None
