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
