#pragma once

#include <cstddef>
#include <string>
#include <vector>

namespace musicmetadata {

constexpr size_t kMaxPictureBytes = 32U * 1024U * 1024U;
constexpr size_t kMaxPictureBase64Chars = 4 * kMaxPictureBytes / 3 + 8;
constexpr size_t kMaxPictureCount = 8;

void appendJsonString(std::string &out, const std::string &value);
void appendJsonStringArray(std::string &out, const std::vector<std::string> &values);
void appendBase64(std::string &out, const unsigned char *data, size_t length);
std::vector<unsigned char> fromBase64(const std::string &value);
std::string imageMimeType(const unsigned char *data, size_t length);
std::string extensionFromPath(const std::string &path);
bool isLosslessExtension(const std::string &extension);

} // namespace musicmetadata
