"""Validate the JWTs issued by the Spring Boot API (HS256, issuer 'rentmove').

The Spring API puts the user's email in `sub` and a `roles` list (USER/OWNER/ADMIN)
in the token. This service only *verifies* tokens; it never issues them.
"""
from __future__ import annotations

from dataclasses import dataclass

import jwt


class AuthError(Exception):
    pass


@dataclass(frozen=True)
class Principal:
    email: str
    roles: frozenset[str]

    @property
    def is_admin(self) -> bool:
        return "ADMIN" in self.roles

    @property
    def is_owner(self) -> bool:
        return "OWNER" in self.roles or self.is_admin


def decode_token(token: str, secret: str, issuer: str = "rentmove") -> Principal:
    try:
        claims = jwt.decode(
            token, secret, algorithms=["HS256"], issuer=issuer,
            options={"require": ["exp", "iss", "sub"]},
        )
    except jwt.PyJWTError as e:  # expired, bad signature, wrong issuer, malformed...
        raise AuthError(str(e)) from e
    roles = claims.get("roles") or []
    if isinstance(roles, str):
        roles = [roles]
    return Principal(email=str(claims["sub"]), roles=frozenset(str(r).removeprefix("ROLE_") for r in roles))
