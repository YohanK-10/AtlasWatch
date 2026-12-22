package com.atlasmind.atlaswatch.service;

import com.atlasmind.atlaswatch.models.Movie;

import java.util.List;
import java.util.Set;

/**
 * What the person's answers allow, decided over the whole catalog before any
 * candidate pool is drawn.
 *
 * @param ineligibleMovieIds catalog films the answers rule out
 * @param closestMatches films that fit better than the tier the answers settled
 *                       on, but were too few to fill the request alone. Sampling
 *                       must not lose them.
 */
record CatalogEligibility(Set<Long> ineligibleMovieIds, List<Movie> closestMatches) {
    static final CatalogEligibility UNRESTRICTED = new CatalogEligibility(Set.of(), List.of());
}
