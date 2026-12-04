package com.memkeep.app.ai;

import java.util.List;

/** LLM 实体抽取请求（Python /extract 契约） */
public record ExtractRequest(String text, String hint) {
}
