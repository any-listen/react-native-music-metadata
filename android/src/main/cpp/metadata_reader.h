#pragma once

#include <string>

namespace musicmetadata {

std::string readMetadataJson(const std::string &path, bool full, bool skipCovers);
std::string readPictureJson(const std::string &path);
std::string readLyricsText(const std::string &path);

} // namespace musicmetadata
