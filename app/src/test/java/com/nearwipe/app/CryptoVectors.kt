package com.nearwipe.app

/** Vectores cripto generados por la implementación de referencia en Python
 *  (tools/gen_vectors.py). NO editar a mano: regenerar. */
object CryptoVectors {
    const val HKDF_IKM = "1b41e5387caf6b3f7aa9aa8222b69a0f716adc19fadb2c31eafa88f838eab273"
    const val HKDF_SALT = "4e656172576970652d76312d73616c74"
    const val HKDF_INFO = "4e656172576970652d73657373696f6e2d6b65792d76313a313335373930"
    const val HKDF_OKM = "db7598a1dbb7150a9c83406f3d3b539d0554801de7907c2a2af438d98b37c833"
    const val AEAD_KEY = "db7598a1dbb7150a9c83406f3d3b539d0554801de7907c2a2af438d98b37c833"
    const val AEAD_NONCE = "aabbccdd0000000000000007"
    const val AEAD_PLAINTEXT = "01"
    const val AEAD_CIPHERTEXT = "7da4f71a11e7b4259fc90f018203e87d06"
    const val FRAME_STATUS_HEX = "4e5702050011aabbccdd00000000000000077da4f71a11e7b4259fc90f018203e87d06"
    const val PIN = "135790"
    const val POINT_A_HEX = "0403a1cea8e6373cea5cd2b3346ac1f8aaff9857000847d945bde04ec1f1b1f6e753116a25465601ab85ca892f2bb1cbb46e9c8d87d19d139eab7ef8ddd8ffa1d3"
    const val POINT_B_HEX = "04bd629835defd5cb0f5470b7c8e34147b2baa6f2fdb61ce578f271c921b9f48f78a611ccc4a762e8cb5bf40b9de8a8d76f80d45a6b9b71b757e6034c2abe59b23"
}
