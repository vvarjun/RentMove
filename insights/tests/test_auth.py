import time

import jwt
import pytest

from app.auth import AuthError, decode_token

SECRET = "x" * 40


def make(**over):
    claims = {"iss": "rentmove", "sub": "Owner@Example.com", "roles": ["OWNER"], "exp": int(time.time()) + 600}
    claims.update(over)
    return jwt.encode({k: v for k, v in claims.items() if v is not None}, SECRET, algorithm="HS256")


def test_valid_token_yields_principal():
    p = decode_token(make(), SECRET)
    assert p.email == "Owner@Example.com" and p.is_owner and not p.is_admin


def test_admin_counts_as_owner():
    assert decode_token(make(roles=["ADMIN"]), SECRET).is_owner


def test_role_prefix_and_string_roles_are_normalised():
    assert decode_token(make(roles="ROLE_OWNER"), SECRET).is_owner


@pytest.mark.parametrize("tok", [
    make(exp=int(time.time()) - 10),                                     # expired
    make(iss="someone-else"),                                            # wrong issuer
    make(exp=None),                                                      # exp missing
    jwt.encode({"iss": "rentmove", "sub": "a", "exp": int(time.time()) + 60}, "y" * 40, algorithm="HS256"),  # wrong key
    jwt.encode({"iss": "rentmove", "sub": "a", "exp": int(time.time()) + 60}, SECRET, algorithm="HS512"),    # wrong alg
    "not-a-token",
])
def test_bad_tokens_are_rejected(tok):
    with pytest.raises(AuthError):
        decode_token(tok, SECRET)


def test_user_role_is_not_owner():
    assert not decode_token(make(roles=["USER"]), SECRET).is_owner
