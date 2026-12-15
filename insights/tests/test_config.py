import pytest

from app.config import Settings


def env(monkeypatch, **kv):
    for k in ("INSIGHTS_ENV", "AGREEMENT_GENERATION_ENABLED"):
        monkeypatch.delenv(k, raising=False)
    monkeypatch.setenv("JWT_SECRET", "x" * 40)
    for k, v in kv.items():
        monkeypatch.setenv(k, v)


def test_agreements_enabled_by_default_in_dev(monkeypatch):
    env(monkeypatch)
    assert Settings.from_env().agreements_enabled is True


def test_agreements_disabled_by_default_in_prod(monkeypatch):
    env(monkeypatch, INSIGHTS_ENV="prod")
    assert Settings.from_env().agreements_enabled is False


@pytest.mark.parametrize("env_name,flag,expected", [("prod", "true", True), ("dev", "false", False), ("prod", "TRUE", True)])
def test_explicit_flag_wins(monkeypatch, env_name, flag, expected):
    env(monkeypatch, INSIGHTS_ENV=env_name, AGREEMENT_GENERATION_ENABLED=flag)
    assert Settings.from_env().agreements_enabled is expected


@pytest.mark.parametrize("env_name,expected", [("dev", True), ("prod", False)])
def test_empty_flag_counts_as_unset(monkeypatch, env_name, expected):
    """docker-compose passes AGREEMENT_GENERATION_ENABLED="" when the variable is not set."""
    env(monkeypatch, INSIGHTS_ENV=env_name, AGREEMENT_GENERATION_ENABLED="")
    assert Settings.from_env().agreements_enabled is expected


def test_missing_jwt_secret_is_an_error(monkeypatch):
    monkeypatch.delenv("JWT_SECRET", raising=False)
    with pytest.raises(RuntimeError):
        Settings.from_env()


def test_repository_module_exposes_the_postgres_implementation():
    """Guards against the class being lost in an edit: main.py imports it at startup."""
    import ast
    import pathlib
    root = pathlib.Path(__file__).resolve().parents[1] / "app"
    tree = ast.parse((root / "repository.py").read_text())
    classes = {n.name: {m.name for m in n.body if isinstance(m, ast.FunctionDef)} for n in tree.body if isinstance(n, ast.ClassDef)}
    needed = classes["Repository"] - {"__init__"}
    assert "PostgresRepository" in classes
    assert needed <= classes["PostgresRepository"], needed - classes["PostgresRepository"]
    main_imports = [n for n in ast.parse((root / "main.py").read_text()).body
                    if isinstance(n, ast.ImportFrom) and n.module == "repository"]
    for imp in main_imports:
        for alias in imp.names:
            assert alias.name in classes, alias.name
