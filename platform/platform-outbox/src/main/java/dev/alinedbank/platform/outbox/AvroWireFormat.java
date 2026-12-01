package dev.alinedbank.platform.outbox;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import org.apache.avro.io.BinaryEncoder;
import org.apache.avro.io.EncoderFactory;
import org.apache.avro.specific.SpecificDatumWriter;
import org.apache.avro.specific.SpecificRecord;

/**
 * Schema Registry's wire format: a zero byte, the schema id as a big-endian 32-bit integer, then
 * the Avro binary encoding of the record. Any Confluent deserializer can read it.
 */
final class AvroWireFormat {

  /** First byte of every message in the wire format. */
  private static final byte MAGIC_BYTE = 0;

  /** Size of the schema id. */
  private static final int ID_SIZE = 4;

  /** Not instantiable. */
  private AvroWireFormat() {}

  /**
   * Encodes a record.
   *
   * @param schemaId the id Schema Registry gave the record's schema under the topic's subject
   * @param record the record
   * @return the encoded bytes
   */
  static byte[] write(int schemaId, SpecificRecord record) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.write(MAGIC_BYTE);
    out.writeBytes(ByteBuffer.allocate(ID_SIZE).putInt(schemaId).array());
    BinaryEncoder encoder = EncoderFactory.get().directBinaryEncoder(out, null);
    try {
      new SpecificDatumWriter<SpecificRecord>(record.getSchema()).write(record, encoder);
      encoder.flush();
    } catch (IOException failure) {
      // Writing to memory does not fail; Avro declares the exception for streams in general.
      throw new UncheckedIOException(failure);
    }
    return out.toByteArray();
  }
}
