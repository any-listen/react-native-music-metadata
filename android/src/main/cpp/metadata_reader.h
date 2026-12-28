#pragma once

#include <string>

namespace TagLib {
  class IOStream;
}

namespace musicmetadata {

std::string readMetadataJson(const std::string &path, bool full, bool skipCovers);
std::string readMetadataJson(
  TagLib::IOStream *stream,
  const std::string &extension,
  bool full,
  bool skipCovers);
std::string readPictureJson(const std::string &path);
std::string readLyricsText(const std::string &path);

} // namespace musicmetadata
