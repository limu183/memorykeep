package com.memkeep.app.ai;

import java.util.List;

/** Embedding 请求（Python /embed 契约） */
public record EmbedRequest(List<String> texts) {
}
