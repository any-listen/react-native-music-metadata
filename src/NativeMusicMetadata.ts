import { TurboModuleRegistry, type TurboModule } from 'react-native';

export interface MetadataWriteSpec {
  title?: string;
  artists?: ReadonlyArray<string>;
  album?: string;
  date?: string;
  year?: number;
  releaseDate?: string;
  trackNumber?: number;
  discNumber?: number;
  lyrics?: string;
  picture?: ReadonlyArray<PictureSpec>;
}

export interface PictureSpec {
  format: string;
  data: string;
  type?: string;
}

export interface Spec extends TurboModule {
  readMetadata(
    filePath: string,
    full: boolean,
    skipCovers: boolean
  ): Promise<string | null>;
  readMetadataBuffer(
    base64Buffer: string,
    full: boolean,
    mimeType: string | null,
    skipCovers: boolean
  ): Promise<string | null>;
  readMetadataUrl(
    url: string,
    full: boolean,
    optionsJson: string
  ): Promise<string | null>;
  readPic(filePath: string, isReadFile: boolean): Promise<string | null>;
  readLyric(filePath: string, isReadFile: boolean): Promise<string>;
  writeMetadata(
    filePath: string,
    metadata: MetadataWriteSpec,
    isOverwrite: boolean
  ): Promise<void>;
}

export default TurboModuleRegistry.getEnforcing<Spec>('MusicMetadata');
