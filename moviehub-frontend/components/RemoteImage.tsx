/* eslint-disable @next/next/no-img-element */

"use client";

import { useEffect, useRef, useState } from "react";
import type { ImgHTMLAttributes } from "react";

type Props = Omit<ImgHTMLAttributes<HTMLImageElement>, "src"> & {
  src?: string | null;
  fallbackSrc: string;
};

export default function RemoteImage({
  src,
  fallbackSrc,
  alt,
  className = "",
  onError,
  ...props
}: Props) {
  const [currentSrc, setCurrentSrc] = useState(src || fallbackSrc);
  const [loadedSrc, setLoadedSrc] = useState<string | null>(null);
  const ref = useRef<HTMLImageElement>(null);

  useEffect(() => {
    setCurrentSrc(src || fallbackSrc);
  }, [fallbackSrc, src]);

  useEffect(() => {
    // A cached image can finish before React attaches onLoad.
    const image = ref.current;
    if (image?.complete && image.naturalWidth > 0) setLoadedSrc(currentSrc);
  }, [currentSrc]);

  return (
    <img
      {...props}
      ref={ref}
      src={currentSrc}
      alt={alt}
      data-loaded={loadedSrc === currentSrc}
      className={`fade-img ${className}`}
      onLoad={() => setLoadedSrc(currentSrc)}
      onError={(event) => {
        if (currentSrc !== fallbackSrc) {
          setCurrentSrc(fallbackSrc);
        } else {
          // Show the alt text instead of an invisible image.
          setLoadedSrc(currentSrc);
        }
        onError?.(event);
      }}
    />
  );
}
