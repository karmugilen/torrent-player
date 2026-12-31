#![forbid(unsafe_code)]

pub use wt_meta::bencode;
pub mod codec;
pub mod ext;
pub mod fast_core;
pub mod handshake;
pub mod holepunch;
pub mod message;
pub mod mse;
pub mod transport;
mod udp_batch;
pub mod utp;

// Re-export common types
pub use codec::{
    decode_message, FramedReader, FramedWriter, MsgWriterStats, PeerConnMsgWriter,
    DEFAULT_MAX_MESSAGE_LENGTH, WRITE_BUFFER_HIGH_WATER_LEN,
};
pub use ext::{
    ExtendedHandshake, LocalLtepProtocolMap, MetadataMsg, MetadataMsgType, PexMsg,
    EXTENSION_NAME_METADATA, EXTENSION_NAME_PEX, METADATA_PIECE_SIZE,
};
pub use holepunch::{
    HolepunchError, HolepunchMsg, HolepunchMsgType, EXTENSION_NAME_HOLEPUNCH,
};
pub use handshake::{
    default_peer_extension_bytes, encode_handshake, handshake, handshake_incoming, read_handshake,
    write_handshake, HandshakeResult, PeerExtensionBits, EXTENSION_BIT_DHT, EXTENSION_BIT_FAST,
    EXTENSION_BIT_LTEP, EXTENSION_BIT_V2_UPGRADE, HANDSHAKE_LEN, PROTOCOL_HEADER, PROTOCOL_STR,
};
pub use message::{
    marshal_bitfield, unmarshal_bitfield, validate_hash_request, Message, MessageType,
    HASH_REQUEST_MAX_LENGTH, HASH_REQUEST_SEND_MAX_LENGTH,
};
pub use mse::{
    default_crypto_selector, handle_encryption, initiate_handshake, receive_handshake,
    CryptoMethod, HeaderObfuscationPolicy, MseStream, ReceiverResult,
};
pub use transport::{
    dial_peer, dial_tcp, dial_utp, listen_dual_stack_tcp, listen_dual_stack_utp, listen_tcp,
    listen_utp, WireStream,
};
pub use utp::{split_extensions, PacketHeader, UtpSocket, UtpStream};
