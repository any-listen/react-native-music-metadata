#pragma once

#include <jni.h>

#include <string>

#include <tbytevector.h>
#include <tiostream.h>

namespace musicmetadata {

class RemoteJniIOStream : public TagLib::IOStream
{
public:
  RemoteJniIOStream(JNIEnv *env, jobject source, std::string name);
  ~RemoteJniIOStream() override;

  RemoteJniIOStream(const RemoteJniIOStream &) = delete;
  RemoteJniIOStream &operator=(const RemoteJniIOStream &) = delete;

  TagLib::FileName name() const override;
  TagLib::ByteVector readBlock(size_t length) override;
  void writeBlock(const TagLib::ByteVector &data) override;
  void insert(const TagLib::ByteVector &data, TagLib::offset_t start = 0, size_t replace = 0) override;
  void removeBlock(TagLib::offset_t start = 0, size_t length = 0) override;
  bool readOnly() const override;
  bool isOpen() const override;
  void seek(TagLib::offset_t offset, Position p = Beginning) override;
  TagLib::offset_t tell() const override;
  TagLib::offset_t length() override;
  void truncate(TagLib::offset_t length) override;

  bool hasError() const { return !m_error.empty(); }
  const std::string &errorMessage() const { return m_error; }

private:
  void setError(const std::string &message);
  std::string queryLastError(const std::string &fallback);

  JNIEnv *m_env;
  jobject m_source;
  jmethodID m_lengthMethod { nullptr };
  jmethodID m_readMethod { nullptr };
  jmethodID m_lastErrorMethod { nullptr };
  std::string m_name;
  TagLib::offset_t m_length { 0 };
  TagLib::offset_t m_position { 0 };
  std::string m_error;
  bool m_open { false };
};

} // namespace musicmetadata
