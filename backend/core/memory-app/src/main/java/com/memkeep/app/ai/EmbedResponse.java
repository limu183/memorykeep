package com.memkeep.app.ai;

import java.util.List;

/** Embedding 响应（Python /embed 契约） */
public record EmbedResponse(List<float[]> vectors, String model, int dimension) {
}
