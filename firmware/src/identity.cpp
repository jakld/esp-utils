#include "identity.h"

#include <Preferences.h>
#include <esp_random.h>
#include <mbedtls/ecdsa.h>
#include <mbedtls/platform_util.h>
#include <mbedtls/sha256.h>

namespace identity {
namespace {
constexpr size_t kPrivate = 32, kPublic = 65, kNonce = 32;
constexpr char kPurpose[] = "EspUtils device 1";  // A signature made here is good for nothing else.

struct Key {
  uint8_t secret[kPrivate];
  uint8_t point[kPublic];  // Uncompressed: 04, X, Y
};

// Called with Bluetooth running, which feeds the hardware generator with real noise.
int random(void *, uint8_t *out, size_t size) {
  esp_fill_random(out, size);
  return 0;
}

struct Curve {
  mbedtls_ecdsa_context ec;
  Curve() { mbedtls_ecdsa_init(&ec); }
  ~Curve() { mbedtls_ecdsa_free(&ec); }
};

bool create(Key &key) {
  Curve curve;
  size_t size = 0;
  return mbedtls_ecdsa_genkey(&curve.ec, MBEDTLS_ECP_DP_SECP256R1, random, nullptr) == 0 &&
         mbedtls_mpi_write_binary(&curve.ec.MBEDTLS_PRIVATE(d), key.secret, kPrivate) == 0 &&
         mbedtls_ecp_point_write_binary(&curve.ec.MBEDTLS_PRIVATE(grp), &curve.ec.MBEDTLS_PRIVATE(Q), MBEDTLS_ECP_PF_UNCOMPRESSED,
                                        &size, key.point, kPublic) == 0 &&
         size == kPublic;
}

// Only what is really in flash counts, otherwise the device would be a stranger after the next start.
const char *load(Key &key) {
  Preferences prefs;
  if (!prefs.begin("identity", false)) return "storage";
  if (prefs.getBytesLength("p256") != sizeof(key) || prefs.getBytes("p256", &key, sizeof(key)) != sizeof(key)) {
    if (!create(key)) return "failed";
    if (prefs.putBytes("p256", &key, sizeof(key)) != sizeof(key)) return "storage";
  }
  return nullptr;
}

void hex(JsonObject out, const char *name, const uint8_t *data, size_t size) {
  String text;
  text.reserve(size * 2);
  for (size_t i = 0; i < size; i++) {
    char digits[3];
    snprintf(digits, sizeof(digits), "%02X", data[i]);
    text += digits;
  }
  out[name] = text;
}

bool parse(const char *text, uint8_t *out, size_t size) {
  if (!text || strlen(text) != size * 2) return false;
  for (size_t i = 0; i < size; i++) {
    if (!isxdigit(text[2 * i]) || !isxdigit(text[2 * i + 1])) return false;
    const char digits[] = {text[2 * i], text[2 * i + 1], 0};
    out[i] = strtoul(digits, nullptr, 16);
  }
  return true;
}

const char *sign(const Key &key, const uint8_t *nonce, JsonObject out) {
  uint8_t message[sizeof(kPurpose) - 1 + kNonce], hash[32], signature[MBEDTLS_ECDSA_MAX_LEN];
  memcpy(message, kPurpose, sizeof(kPurpose) - 1);
  memcpy(message + sizeof(kPurpose) - 1, nonce, kNonce);
  Curve curve;
  size_t size = 0;
  if (mbedtls_sha256(message, sizeof(message), hash, 0) != 0 ||
      mbedtls_ecp_group_load(&curve.ec.MBEDTLS_PRIVATE(grp), MBEDTLS_ECP_DP_SECP256R1) != 0 ||
      mbedtls_mpi_read_binary(&curve.ec.MBEDTLS_PRIVATE(d), key.secret, kPrivate) != 0 ||
      mbedtls_ecdsa_write_signature(&curve.ec, MBEDTLS_MD_SHA256, hash, sizeof(hash), signature, sizeof(signature), &size, random,
                                    nullptr) != 0) {
    return "failed";
  }
  hex(out, "key", key.point, kPublic);
  hex(out, "sig", signature, size);
  return nullptr;
}
}  // namespace

const char *prove(JsonObjectConst in, JsonObject out) {
  uint8_t nonce[kNonce];
  if (!parse(in["nonce"] | static_cast<const char *>(nullptr), nonce, kNonce)) return "bad_nonce";
  Key key;
  const char *error = load(key);
  if (!error) error = sign(key, nonce, out);
  mbedtls_platform_zeroize(&key, sizeof(key));
  return error;
}
}  // namespace identity
