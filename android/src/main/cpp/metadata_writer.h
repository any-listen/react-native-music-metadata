#pragma once

#include <string>
#include <vector>

namespace musicmetadata {

struct MetadataWriteRequest {
  bool overwrite = false;
  bool hasTitle = false;
  std::string title;
  bool hasArtists = false;
  std::vector<std::string> artists;
  bool hasAlbum = false;
  std::string album;
  bool hasDate = false;
  std::string date;
  bool hasYear = false;
  std::string year;
  bool hasReleaseDate = false;
  std::string releaseDate;
  bool hasTrackNumber = false;
  std::string trackNumber;
  bool hasDiscNumber = false;
  std::string discNumber;
  bool hasLyrics = false;
  std::string lyrics;
  bool hasPictures = false;
  std::vector<std::string> pictures;
  std::vector<std::string> pictureFormats;
  std::vector<std::string> pictureTypes;
};

void writeMetadataFile(const std::string &path, const MetadataWriteRequest &request);

} // namespace musicmetadata
