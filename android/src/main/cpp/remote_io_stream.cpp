#include "remote_io_stream.h"

#include "jni_helpers.h"

#include <limits>
#include <utility>

namespace musicmetadata {

RemoteJniIOStream::RemoteJniIOStream(JNIEnv *env, jobject source, std::string name) :
  m_env(env),
  m_source(source),
  m_name(std::move(name))
{
  if(m_env == nullptr || m_source == nullptr) {
    setError("Remote metadata source is unavailable.");
    return;
  }

  jclass sourceClass = m_env->GetObjectClass(m_source);
  if(sourceClass == nullptr || m_env->ExceptionCheck()) {
    if(m_env->ExceptionCheck()) m_env->ExceptionClear();
    if(sourceClass != nullptr) m_env->DeleteLocalRef(sourceClass);
    setError("Unable to inspect the remote metadata source.");
    return;
  }

  m_lengthMethod = m_env->GetMethodID(sourceClass, "length", "()J");
  if(m_env->ExceptionCheck()) m_env->ExceptionClear();
  m_readMethod = m_env->GetMethodID(sourceClass, "read", "(JI)[B");
  if(m_env->ExceptionCheck()) m_env->ExceptionClear();
  m_lastErrorMethod = m_env->GetMethodID(sourceClass, "lastError", "()Ljava/lang/String;");
  if(m_env->ExceptionCheck()) m_env->ExceptionClear();
  m_env->DeleteLocalRef(sourceClass);

  if(m_lengthMethod == nullptr || m_readMethod == nullptr) {
    setError("Remote metadata source does not provide the required methods.");
    return;
  }

  const jlong length = m_env->CallLongMethod(m_source, m_lengthMethod);
  if(m_env->ExceptionCheck()) {
    m_env->ExceptionClear();
    setError("Unable to read the remote file length.");
    return;
  }
  if(length < 0) {
    setError("Remote metadata source returned an invalid length.");
    return;
  }

  m_length = static_cast<TagLib::offset_t>(length);
  m_position = 0;
  m_open = true;
}

RemoteJniIOStream::~RemoteJniIOStream() = default;

TagLib::FileName RemoteJniIOStream::name() const
{
  return m_name.c_str();
}

TagLib::ByteVector RemoteJniIOStream::readBlock(size_t length)
{
  if(!m_open || hasError() || m_readMethod == nullptr)
    return {};
  if(length == 0 || m_position >= m_length)
    return {};

  const auto available = static_cast<unsigned long long>(m_length - m_position);
  size_t requested = length;
  if(static_cast<unsigned long long>(requested) > available)
    requested = static_cast<size_t>(available);
  if(requested == 0)
    return {};
  if(requested > static_cast<size_t>(std::numeric_limits<jint>::max())) {
    setError("Requested remote read is too large.");
    return {};
  }

  jvalue arguments[2];
  arguments[0].j = static_cast<jlong>(m_position);
  arguments[1].i = static_cast<jint>(requested);
  auto array = static_cast<jbyteArray>(
    m_env->CallObjectMethodA(m_source, m_readMethod, arguments));
  if(m_env->ExceptionCheck()) {
    m_env->ExceptionClear();
    setError("Remote metadata read failed.");
    return {};
  }
  if(array == nullptr) {
    setError(queryLastError("Remote metadata read returned no data."));
    return {};
  }

  const jsize count = m_env->GetArrayLength(array);
  if(count <= 0) {
    m_env->DeleteLocalRef(array);
    setError(queryLastError("Remote metadata read failed."));
    return {};
  }
  if(static_cast<size_t>(count) > requested) {
    m_env->DeleteLocalRef(array);
    setError("Remote metadata source returned more data than requested.");
    return {};
  }
  if(static_cast<size_t>(count) < requested) {
    m_env->DeleteLocalRef(array);
    setError("Unexpected end of remote metadata response.");
    return {};
  }

  TagLib::ByteVector data(static_cast<unsigned int>(count));
  m_env->GetByteArrayRegion(array, 0, count, reinterpret_cast<jbyte *>(data.data()));
  m_env->DeleteLocalRef(array);
  if(m_env->ExceptionCheck()) {
    m_env->ExceptionClear();
    setError("Failed to copy remote metadata bytes.");
    return {};
  }

  m_position += count;
  return data;
}

void RemoteJniIOStream::writeBlock(const TagLib::ByteVector &)
{
}

void RemoteJniIOStream::insert(const TagLib::ByteVector &, TagLib::offset_t, size_t)
{
}

void RemoteJniIOStream::removeBlock(TagLib::offset_t, size_t)
{
}

bool RemoteJniIOStream::readOnly() const
{
  return true;
}

bool RemoteJniIOStream::isOpen() const
{
  return m_open && !hasError();
}

void RemoteJniIOStream::seek(TagLib::offset_t offset, Position p)
{
  TagLib::offset_t base = 0;
  switch(p) {
  case Beginning:
    base = 0;
    break;
  case Current:
    base = m_position;
    break;
  case End:
    base = m_length;
    break;
  default:
    return;
  }
  if(offset > 0 && base > std::numeric_limits<TagLib::offset_t>::max() - offset)
    return;
  const TagLib::offset_t target = base + offset;
  if(target < 0)
    return;
  m_position = target;
}

TagLib::offset_t RemoteJniIOStream::tell() const
{
  return m_position;
}

TagLib::offset_t RemoteJniIOStream::length()
{
  return m_length;
}

void RemoteJniIOStream::truncate(TagLib::offset_t)
{
}

void RemoteJniIOStream::setError(const std::string &message)
{
  if(m_error.empty())
    m_error = message;
  m_open = false;
}

std::string RemoteJniIOStream::queryLastError(const std::string &fallback)
{
  if(m_env == nullptr || m_source == nullptr || m_lastErrorMethod == nullptr)
    return fallback;
  auto value = static_cast<jstring>(m_env->CallObjectMethod(m_source, m_lastErrorMethod));
  if(m_env->ExceptionCheck()) {
    m_env->ExceptionClear();
    return fallback;
  }
  if(value == nullptr)
    return fallback;
  std::string result = toUtf8(m_env, value);
  m_env->DeleteLocalRef(value);
  return result.empty() ? fallback : result;
}

} // namespace musicmetadata
