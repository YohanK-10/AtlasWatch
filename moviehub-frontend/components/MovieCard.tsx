"use client";

import Link from "next/link";
import RemoteImage from "@/components/RemoteImage";
import { POSTER_PLACEHOLDER, posterUrl } from "@/lib/types";

interface Props {
  tmdbId: number;
  title: string;
  posterPath: string | null;
  rating?: number;
  releaseDate?: string;
}

export default function MovieCard({
  tmdbId,
  title,
  posterPath,
  rating,
  releaseDate,
}: Props) {
  const year = releaseDate?.split("-")[0];
  const facts = [year, rating !== undefined && rating > 0 ? `${rating.toFixed(1)} / 10` : "Unrated"].filter(Boolean);

  return (
    <Link href={`/movie/${tmdbId}`} prefetch={false} className="group block rounded-2xl">
      <div className="media aspect-[2/3] rounded-2xl">
        <RemoteImage
          src={posterUrl(posterPath, "w342")}
          fallbackSrc={POSTER_PLACEHOLDER}
          alt=""
          className="zoom-img h-full w-full object-cover"
          loading="lazy"
        />
      </div>
      <p className="mt-3 line-clamp-2 text-[0.9375rem] font-medium leading-5">{title}</p>
      <p className="mt-1 text-sm text-muted">{facts.join(" · ")}</p>
    </Link>
  );
}
