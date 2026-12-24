from typing import Literal

from pydantic import BaseModel, Field


class ChatMessage(BaseModel):
    role: Literal["system", "user", "assistant"]
    content: str = Field(min_length=1, max_length=50_000)


class ChatRequest(BaseModel):
    model: Literal["W Synax", "W Clarix", "W Velocx", "W Code"]
    messages: list[ChatMessage] = Field(min_length=1, max_length=100)
    # None is deliberate: reasoning models may reject arbitrary temperature.
    temperature: float | None = Field(default=None, ge=0, le=2)
