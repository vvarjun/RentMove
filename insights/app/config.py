from __future__ import annotations

import os
from dataclasses import dataclass


@dataclass(frozen=True)
class Settings:
    database_url: str
    jwt_secret: str
    jwt_issuer: str = "rentmove"
    cors_origins: tuple[str, ...] = ()
    agreements_enabled: bool = True

    @staticmethod
    def from_env() -> "Settings":
        secret = os.environ.get("JWT_SECRET", "")
        if not secret:
            raise RuntimeError("JWT_SECRET must be set to the same value as the Spring API's app.jwt-secret")
        url = os.environ.get("DATABASE_URL", "postgresql://rentmove:rentmove_dev@localhost:5432/rentmove")
        origins = tuple(o.strip() for o in os.environ.get("CORS_ORIGINS", "").split(",") if o.strip())
        env = os.environ.get("INSIGHTS_ENV", "dev").lower()
        flag = os.environ.get("AGREEMENT_GENERATION_ENABLED")
        # Off by default in prod until the template has had legal review, like the Spring agreement writes.
        # An empty value (docker-compose passes one when the variable is unset) means "not set".
        enabled = (flag.strip().lower() == "true") if flag and flag.strip() else env != "prod"
        return Settings(database_url=url, jwt_secret=secret, cors_origins=origins, agreements_enabled=enabled)
