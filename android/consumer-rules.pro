# Methods called from native code via JNI in remote_io_stream.cpp.
-keepclassmembers class com.musicmetadata.HttpRangeSource {
  public long length();
  public byte[] read(long, int);
  public java.lang.String lastError();
}
