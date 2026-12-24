from pydantic import BaseModel, Field

class ChatMessage(BaseModel):
    role: str = Field(pattern="^(system|user|assistant)$")
    content: str = Field(min_length=1)

class ChatRequest(BaseModel):
    model: str = Field(pattern="^(W Synax|W Clarix|W Velocx|W Code)$")
    messages: list[ChatMessage] = Field(min_length=1)
    temperature: float = Field(default=0.7, ge=0, le=2)
