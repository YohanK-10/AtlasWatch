package com.atlasmind.atlaswatch.repository;

/** One genre or keyword name attached to a movie, without loading the entities. */
public record MovieLabel(Long movieId, String name) {
}
