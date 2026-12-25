import MusicMetadata from './NativeMusicMetadata';
import type {
  MusicMetadataCommon,
  MusicMetadataFull,
  MusicMetadataWrite,
  Picture,
  ReadMetadataOptions,
} from './types';

export async function readMetadata(
  filePath: string,
  options?: ReadMetadataOptions
): Promise<MusicMetadataCommon | null> {
  return parseResult<MusicMetadataCommon>(
    await MusicMetadata.readMetadata(
      filePath,
      false,
      options?.skipCovers ?? false
    )
  );
}

export async function readMetadataBuffer(
  base64Buffer: string,
  mimeType?: string,
  options?: ReadMetadataOptions
): Promise<MusicMetadataCommon | null> {
  return parseResult<MusicMetadataCommon>(
    await MusicMetadata.readMetadataBuffer(
      base64Buffer,
      false,
      mimeType ?? null,
      options?.skipCovers ?? false
    )
  );
}

export async function readMetadataFull(
  filePath: string,
  options?: ReadMetadataOptions
): Promise<MusicMetadataFull | null> {
  return parseResult<MusicMetadataFull>(
    await MusicMetadata.readMetadata(
      filePath,
      true,
      options?.skipCovers ?? false
    )
  );
}

export async function readMetadataFullBuffer(
  base64Buffer: string,
  mimeType?: string,
  options?: ReadMetadataOptions
): Promise<MusicMetadataFull | null> {
  return parseResult<MusicMetadataFull>(
    await MusicMetadata.readMetadataBuffer(
      base64Buffer,
      true,
      mimeType ?? null,
      options?.skipCovers ?? false
    )
  );
}

export async function readPic(
  filePath: string,
  isReadFile = true
): Promise<Picture | null> {
  return parseResult<Picture>(
    await MusicMetadata.readPic(filePath, isReadFile)
  );
}

export function readLyric(
  filePath: string,
  isReadFile = true
): Promise<string> {
  return MusicMetadata.readLyric(filePath, isReadFile);
}

export function writeMetadata(
  filePath: string,
  metadata: MusicMetadataWrite,
  isOverwrite = false
): Promise<void> {
  return MusicMetadata.writeMetadata(filePath, metadata, isOverwrite);
}

function parseResult<T>(json: string | null): T | null {
  return json === null ? null : (JSON.parse(json) as T);
}
