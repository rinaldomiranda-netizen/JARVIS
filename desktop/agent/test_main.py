from fastapi.testclient import TestClient
import main


def test_status_does_not_expose_screen_content():
    response = TestClient(main.app).get("/status")
    assert response.status_code == 200
    data = response.json()
    assert data["name"] == "JARVIS Desktop Control"
    assert data["scope"] == "local computer only"


def test_screen_requires_authentication_when_token_is_not_configured():
    old_token = main.TOKEN
    try:
        main.TOKEN = ""
        response = TestClient(main.app).get("/screen")
        assert response.status_code == 503
    finally:
        main.TOKEN = old_token


def test_mouse_actions_require_authentication():
    old_token = main.TOKEN
    try:
        main.TOKEN = ""
        response = TestClient(main.app).post(
            "/click", json={"x": 20, "y": 20, "button": "left"}
        )
        assert response.status_code == 503
    finally:
        main.TOKEN = old_token


def test_dashboard_is_served():
    response = TestClient(main.app).get("/")
    assert response.status_code == 200
    assert "JARVIS" in response.text
    assert "connect" in response.text
    assert "open-app" in response.text
    assert "open-url" in response.text
    assert "list-dir" in response.text
    assert "open-item" in response.text
    assert "Listar arquivos" in response.text
    assert "Modo: clique" in response.text


def test_scroll_requires_authentication():
    old_token = main.TOKEN
    try:
        main.TOKEN = ""
        response = TestClient(main.app).post("/scroll", json={"clicks": 5})
        assert response.status_code == 503
    finally:
        main.TOKEN = old_token


def test_open_app_requires_authentication():
    old_token = main.TOKEN
    try:
        main.TOKEN = ""
        response = TestClient(main.app).post("/open-app", json={"app": "notepad"})
        assert response.status_code == 503
    finally:
        main.TOKEN = old_token


def test_open_app_uses_allowlisted_command(monkeypatch):
    old_token = main.TOKEN
    calls = []
    try:
        main.TOKEN = "test-token"
        monkeypatch.setattr(main.subprocess, "Popen", lambda command, shell: calls.append((command, shell)))
        response = TestClient(main.app).post(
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
        response = TestClient(main.app).post(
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
        response = TestClient(main.app).post(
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
        response = TestClient(main.app).post(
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
        response = TestClient(main.app).post(
            "/list-dir",
            headers={"X-Jarvis-Token": "test-token"},
            json={"path": "."},
        )
        assert response.status_code == 200
        data = response.json()
        assert {"name": "Documents", "kind": "folder"} in data["entries"]
        assert {"name": "notes.txt", "kind": "file"} in data["entries"]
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
        response = TestClient(main.app).post(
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
        response = TestClient(main.app).post(
            "/open-item",
            headers={"X-Jarvis-Token": "test-token"},
            json={"path": "guide.pdf"},
        )
        assert response.status_code == 200
        assert calls == [str(document)]
    finally:
        main.TOKEN = old_token
