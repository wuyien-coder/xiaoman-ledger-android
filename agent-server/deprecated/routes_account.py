"""Account, encrypted key and preference endpoints."""
from __future__ import annotations

from fastapi import APIRouter, Depends
from sqlalchemy.orm import Session

from database import get_db
from deps import CurrentUser
from models import User
from responses import new_request_id, ok
from schemas_account import (
    DeleteAccountRequest,
    KeyConfigRequest,
    KeyStatusData,
    PrefsData,
    PrefsUpdateRequest,
    UserData,
)
from services import AuthService, KeyService

router = APIRouter(tags=["account"])


@router.get("/v1/account/me")
def get_me(current: CurrentUser) -> dict:
    return ok(UserData(user_id=current.id, email=current.email,
                       is_active=bool(current.is_active)).model_dump(), new_request_id())


@router.get("/v1/account/key")
def get_key_status(current: CurrentUser, db: Session = Depends(get_db)) -> dict:
    status = KeyService(db).status(current.id)
    return ok(KeyStatusData(**status).model_dump(), new_request_id())


@router.put("/v1/account/key")
def put_key(payload: KeyConfigRequest, current: CurrentUser,
            db: Session = Depends(get_db)) -> dict:
    status = KeyService(db).configure_key(current.id, payload.api_key, payload.provider)
    return ok(KeyStatusData(**status).model_dump(), new_request_id())


@router.delete("/v1/account/key")
def delete_key(current: CurrentUser, db: Session = Depends(get_db)) -> dict:
    KeyService(db).delete_key(current.id)
    return ok({"deleted": True}, new_request_id())


@router.get("/v1/account/prefs")
def get_prefs(current: CurrentUser, db: Session = Depends(get_db)) -> dict:
    return ok(PrefsData(**KeyService(db).get_prefs(current.id)).model_dump(), new_request_id())


@router.put("/v1/account/prefs")
def put_prefs(payload: PrefsUpdateRequest, current: CurrentUser,
              db: Session = Depends(get_db)) -> dict:
    prefs = KeyService(db).update_prefs(current.id, payload.gateway_enabled, payload.model)
    return ok(PrefsData(**prefs).model_dump(), new_request_id())


@router.delete("/v1/account")
def delete_account(payload: DeleteAccountRequest, current: CurrentUser,
                   db: Session = Depends(get_db)) -> dict:
    AuthService(db).delete_account(current, payload.password)
    return ok({"deleted": True}, new_request_id())
