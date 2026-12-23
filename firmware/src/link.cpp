#include "link.h"

#include <esp_mac.h>
#include <freertos/stream_buffer.h>
#include <host/ble_hs.h>
#include <host/util/util.h>
#include <nimble/nimble_port.h>
#include <nimble/nimble_port_freertos.h>
#include <services/gap/ble_svc_gap.h>
#include <services/gatt/ble_svc_gatt.h>

#include <atomic>

#include "board.h"

extern "C" void ble_store_config_init(void);  // Keeps bonds in flash. Has no header.

// The Arduino core frees the Bluetooth memory at startup unless this says otherwise.
extern "C" bool btInUse(void) { return true; }

namespace ble_link {
namespace {
constexpr uint32_t kPairingMs = 60000;
constexpr uint32_t kStrangerMs = 6000;  // A known phone needs less than a second to identify.
constexpr uint32_t kStrangerPairingMs = 40000;  // Enough to answer the phone's pairing dialog.
constexpr uint32_t kLineTimeoutMs = 1000;
constexpr uint32_t kSendBudgetMs = 400;
constexpr uint16_t kNone = BLE_HS_CONN_HANDLE_NONE;

// 7e5a0001-9b1f-4c56-a3d2-6d1c4f2b8e10: service. 0002: app to device. 0003: device to app.
#define ESPUTILS_UUID(n) \
  BLE_UUID128_INIT(0x10, 0x8e, 0x2b, 0x4f, 0x1c, 0x6d, 0xd2, 0xa3, 0x56, 0x4c, 0x1f, 0x9b, n, 0x00, 0x5a, 0x7e)
const ble_uuid128_t kService = ESPUTILS_UUID(0x01);
const ble_uuid128_t kWrite = ESPUTILS_UUID(0x02);
const ble_uuid128_t kNotify = ESPUTILS_UUID(0x03);

Handler handler = nullptr;
void (*badLine)(const char *) = nullptr;
void (*connection)(bool) = nullptr;
SemaphoreHandle_t txLock;
StreamBufferHandle_t rx;  // Bluetooth task writes, main loop reads.
char *line;
size_t length = 0;
bool overflow = false;

uint8_t ownAddress;
uint16_t notifyHandle;
std::atomic<uint16_t> owner{kNone};        // The one connection that may talk.
std::atomic<uint16_t> stranger{kNone};     // Connected, not verified yet.
std::atomic<uint32_t> strangerSince{0};
std::atomic<bool> strangerKnown{false};    // It paired before. Then connecting does not use up an open pairing.
std::atomic<uint32_t> session{0};          // Counts owners. The main loop notices changes even if it was busy.
std::atomic<uint32_t> readableSession{0};  // Which session the bytes in `rx` belong to.
std::atomic<uint32_t> pairingUntil{0};     // 0: closed.
std::atomic<bool> synced{false};
std::atomic<bool> advertisingStale{false};

int onGap(ble_gap_event *event, void *);

void allowBonding(bool allow) {
  // With bonding off a stranger can still encrypt the link, but no key is stored and no identity exchanged,
  // so the link never counts as bonded and verify() turns it away.
  const uint8_t keys = allow ? BLE_SM_PAIR_KEY_DIST_ENC | BLE_SM_PAIR_KEY_DIST_ID : 0;
  ble_hs_cfg.sm_bonding = allow;
  ble_hs_cfg.sm_our_key_dist = keys;
  ble_hs_cfg.sm_their_key_dist = keys;
}

int bondCount() {
  int count = 0;
  ble_store_util_count(BLE_STORE_OBJ_TYPE_PEER_SEC, &count);
  return count;
}

void advertise() {
  if (!synced) return;
  ble_gap_adv_stop();
  // While pairing is open a new phone gets its chance, even if a known one was faster.
  if (stranger != kNone || (owner != kNone && !pairingOpen())) return;
  // Tells the app what to ask for: bit 0 pairing is open, bit 1 knows a phone, then the kind of device. 0xFFFF: no company.
  const uint8_t info[] = {0xFF, 0xFF, 0xE5, static_cast<uint8_t>((pairingOpen() ? 1 : 0) | (bondCount() ? 2 : 0)), board::kKind};
  ble_hs_adv_fields fields{};
  fields.flags = BLE_HS_ADV_F_DISC_GEN | BLE_HS_ADV_F_BREDR_UNSUP;
  fields.uuids128 = &kService;
  fields.num_uuids128 = 1;
  fields.uuids128_is_complete = 1;
  fields.mfg_data = info;
  fields.mfg_data_len = sizeof(info);
  ble_gap_adv_set_fields(&fields);
  ble_hs_adv_fields response{};
  const char *name = ble_svc_gap_device_name();
  response.name = reinterpret_cast<const uint8_t *>(name);
  response.name_len = strlen(name);
  response.name_is_complete = 1;
  ble_gap_adv_rsp_set_fields(&response);
  ble_gap_adv_params params{};
  params.conn_mode = BLE_GAP_CONN_MODE_UND;
  params.disc_mode = BLE_GAP_DISC_MODE_GEN;
  params.itvl_min = BLE_GAP_ADV_ITVL_MS(60);
  params.itvl_max = BLE_GAP_ADV_ITVL_MS(90);
  ble_gap_adv_start(ownAddress, nullptr, BLE_HS_FOREVER, &params, onGap, nullptr);
}

// Lets the connection talk if it is encrypted with a key from an accepted pairing.
void verify(uint16_t handle) {
  ble_gap_conn_desc desc;
  if (ble_gap_conn_find(handle, &desc) != 0) return;
  if (!desc.sec_state.encrypted || !desc.sec_state.bonded) {
    ble_gap_terminate(handle, BLE_ERR_AUTH_FAIL);
    return;
  }
  if (owner == handle) return;
  const uint16_t previous = owner;
  if (previous != kNone && strangerKnown) {
    ble_gap_terminate(handle, BLE_ERR_REM_USER_CONN_TERM);
    return;
  }
  owner = handle;
  stranger = kNone;
  if (!strangerKnown) {
    pairingUntil = 0;
    allowBonding(false);
  }
  if (previous != kNone) ble_gap_terminate(previous, BLE_ERR_REM_USER_CONN_TERM);
  advertise();
  session++;
  ble_gap_set_data_len(handle, 251, 2120);
  ble_gap_upd_params fast{};
  fast.itvl_min = 9;  // 11.25 ms
  fast.itvl_max = 12;
  fast.supervision_timeout = 300;
  ble_gap_update_params(handle, &fast);
}

int onGap(ble_gap_event *event, void *) {
  switch (event->type) {
    case BLE_GAP_EVENT_CONNECT:
      if (event->connect.status == 0) {
        ble_gap_conn_desc desc;
        ble_store_key_sec key{};
        ble_store_value_sec stored;
        if (ble_gap_conn_find(event->connect.conn_handle, &desc) != 0) return 0;
        key.peer_addr = desc.peer_id_addr;
        strangerKnown = ble_store_read_peer_sec(&key, &stored) == 0;
        strangerSince = millis();
        stranger = event->connect.conn_handle;
        // Android and BlueZ then use their stored key, or start pairing.
        ble_gap_security_initiate(event->connect.conn_handle);
      } else {
        advertise();
      }
      return 0;
    case BLE_GAP_EVENT_DISCONNECT: {
      const uint16_t handle = event->disconnect.conn.conn_handle;
      if (owner == handle) {
        owner = kNone;
        session++;
      }
      if (stranger == handle) stranger = kNone;
      advertise();
      return 0;
    }
    case BLE_GAP_EVENT_ENC_CHANGE:
      if (event->enc_change.status != 0) ble_gap_terminate(event->enc_change.conn_handle, BLE_ERR_AUTH_FAIL);
      // A fresh pairing is only bonded once its keys are exchanged, PARING_COMPLETE follows then.
      else if (!pairingOpen()) verify(event->enc_change.conn_handle);
      else {
        ble_gap_conn_desc desc;
        if (ble_gap_conn_find(event->enc_change.conn_handle, &desc) == 0 && desc.sec_state.bonded) verify(desc.conn_handle);
      }
      return 0;
    case BLE_GAP_EVENT_PARING_COMPLETE:
      if (event->pairing_complete.status == 0) verify(event->pairing_complete.conn_handle);
      return 0;
    case BLE_GAP_EVENT_REPEAT_PAIRING: {
      // The phone forgot us. Its old key goes only if someone at the device wants that.
      if (!pairingOpen()) {
        ble_gap_terminate(event->repeat_pairing.conn_handle, BLE_ERR_AUTH_FAIL);  // Ignoring alone lets the phone wait.
        return BLE_GAP_REPEAT_PAIRING_IGNORE;
      }
      ble_gap_conn_desc desc;
      if (ble_gap_conn_find(event->repeat_pairing.conn_handle, &desc) == 0) ble_store_util_delete_peer(&desc.peer_id_addr);
      strangerKnown = false;
      return BLE_GAP_REPEAT_PAIRING_RETRY;
    }
    case BLE_GAP_EVENT_ADV_COMPLETE:
      advertise();
      return 0;
    default:
      return 0;
  }
}

int onAccess(uint16_t handle, uint16_t, ble_gatt_access_ctxt *ctxt, void *) {
  if (ctxt->op != BLE_GATT_ACCESS_OP_WRITE_CHR) return BLE_ATT_ERR_UNLIKELY;
  if (handle != owner) return BLE_ATT_ERR_INSUFFICIENT_AUTHOR;
  uint8_t data[BLE_ATT_ATTR_MAX_LEN];
  uint16_t size = 0;
  if (ble_hs_mbuf_to_flat(ctxt->om, data, sizeof(data), &size) != 0) return BLE_ATT_ERR_INVALID_ATTR_VALUE_LEN;
  // The main loop has not cleared the previous owner's bytes yet.
  if (readableSession != session || xStreamBufferSpacesAvailable(rx) < size) return BLE_ATT_ERR_INSUFFICIENT_RES;
  xStreamBufferSend(rx, data, size, 0);
  return 0;
}

// No encryption flags: with sm_sc_only the stack would then demand a passkey. onAccess() lets only the owner write,
// and verify() makes nobody the owner without encryption and a bond.
const ble_gatt_chr_def kCharacteristics[] = {
    {.uuid = &kWrite.u, .access_cb = onAccess, .flags = BLE_GATT_CHR_F_WRITE | BLE_GATT_CHR_F_WRITE_NO_RSP},
    {.uuid = &kNotify.u, .access_cb = onAccess, .flags = BLE_GATT_CHR_F_NOTIFY, .val_handle = &notifyHandle},
    {},
};
const ble_gatt_svc_def kServices[] = {
    {.type = BLE_GATT_SVC_TYPE_PRIMARY, .uuid = &kService.u, .characteristics = kCharacteristics},
    {},
};

void onSync() {
  ble_hs_util_ensure_addr(0);
  ble_hs_id_infer_auto(0, &ownAddress);
  synced = true;
  advertise();
}

void dispatch() {
  if (overflow) return badLine("too_long");
  if (length == 0) return;
  JsonDocument doc;
  const auto err = deserializeJson(doc, static_cast<const char *>(line), length, DeserializationOption::NestingLimit(8));
  if (err || !doc.is<JsonObject>() || !doc["t"].is<const char *>()) return badLine("bad_json");
  handler(doc);
}

void pollLines() {
  static uint32_t lastByteAt = 0;
  static uint8_t chunk[256];
  // Bounded per call so a flood of input cannot starve the button and the hold watchdog.
  for (int budget = 16; budget > 0; budget--) {
    const size_t n = xStreamBufferReceive(rx, chunk, sizeof(chunk), 0);
    if (n == 0) break;
    for (size_t i = 0; i < n; i++) {
      const char c = static_cast<char>(chunk[i]);
      if (c == '\n') {
        dispatch();
        length = 0;
        overflow = false;
      } else if (c != '\r') {
        if (length < kMaxLine) line[length++] = c;
        else overflow = true;
      }
    }
    lastByteAt = millis();  // Handling a message may have taken long, that is not the sender's fault.
  }
  // A packet without response may get lost when the buffer is full, also one with a line end.
  if ((length > 0 || overflow) && millis() - lastByteAt > kLineTimeoutMs) {
    badLine(overflow ? "too_long" : "bad_json");
    length = 0;
    overflow = false;
  }
}
}  // namespace

void begin(Handler onMessage, void (*onBadLine)(const char *), void (*onConnection)(bool)) {
  handler = onMessage;
  badLine = onBadLine;
  connection = onConnection;
  txLock = xSemaphoreCreateMutex();
  line = static_cast<char *>(malloc(kMaxLine));
  rx = xStreamBufferCreate(kMaxLine + 4096, 1);
  configASSERT(line && rx);

  ESP_ERROR_CHECK(nimble_port_init());
  ble_hs_cfg.sync_cb = onSync;
  ble_hs_cfg.reset_cb = [](int) { synced = false; };
  ble_hs_cfg.store_status_cb = ble_store_util_status_rr;  // A fourth phone replaces the oldest one.
  ble_hs_cfg.sm_io_cap = BLE_HS_IO_NO_INPUT_OUTPUT;
  ble_hs_cfg.sm_sc = 1;
  ble_hs_cfg.sm_sc_only = 1;  // The older method lets anyone who listens in on the pairing calculate the key.
  allowBonding(false);
  ble_svc_gap_init();
  ble_svc_gatt_init();
  ESP_ERROR_CHECK(ble_gatts_count_cfg(kServices));
  ESP_ERROR_CHECK(ble_gatts_add_svcs(kServices));
  uint8_t mac[6];
  esp_read_mac(mac, ESP_MAC_BT);
  char name[20];
  snprintf(name, sizeof(name), "EspUtils %02X%02X", mac[4], mac[5]);
  ble_svc_gap_device_name_set(name);
  ble_store_config_init();
  nimble_port_freertos_init([](void *) {
    nimble_port_run();
    nimble_port_freertos_deinit();
  });
}

void poll() {
  static bool connected = false;
  const uint32_t current = session;
  if (current != readableSession) {
    if (connected) connection(false);
    xStreamBufferReset(rx);
    length = 0;
    overflow = false;
    readableSession = current;
    connected = owner != kNone;
    if (connected) connection(true);
  }
  pollLines();

  const uint32_t until = pairingUntil;
  if (until && static_cast<int32_t>(millis() - until) >= 0) {
    pairingUntil = 0;
    allowBonding(false);
    advertisingStale = true;
  }
  if (advertisingStale.exchange(false)) advertise();
  // Nobody may block the only connection without identifying.
  const uint16_t waiting = stranger;
  if (waiting != kNone && millis() - strangerSince > (pairingOpen() ? kStrangerPairingMs : kStrangerMs)) {
    strangerSince = millis();
    ble_gap_terminate(waiting, BLE_ERR_AUTH_FAIL);
  }
}

void send(const JsonDocument &doc) {
  static bool broken = false;  // The previous line was cut off: end it, so this one is readable.
  String out;
  serializeJson(doc, out);
  out += '\n';
  xSemaphoreTake(txLock, portMAX_DELAY);
  if (broken) out = "\n" + out;
  broken = false;
  const uint16_t handle = owner;
  const uint32_t startedAt = millis();
  size_t sent = 0;
  const uint32_t startedIn = session;
  while (handle != kNone && owner == handle && session == startedIn && sent < out.length()) {
    const uint16_t mtu = ble_att_mtu(handle);
    if (mtu < 23) break;  // Gone.
    const size_t size = std::min<size_t>(mtu - 3, out.length() - sent);
    os_mbuf *om = ble_hs_mbuf_from_flat(out.c_str() + sent, size);
    // On failure the stack frees the buffer. Usually it is only out of buffers until the next radio event.
    if (om && ble_gatts_notify_custom(handle, notifyHandle, om) == 0) {
      sent += size;
    } else if (millis() - startedAt > kSendBudgetMs) {
      broken = sent > 0;
      break;
    } else {
      vTaskDelay(pdMS_TO_TICKS(4));
    }
  }
  xSemaphoreGive(txLock);
}

void ack(int id) {
  if (id < 0) return;
  JsonDocument doc;
  doc["t"] = "ack";
  doc["id"] = id;
  send(doc);
}

void error(int id, const char *code) {
  JsonDocument doc;
  doc["t"] = "err";
  if (id >= 0) doc["id"] = id;
  doc["code"] = code;
  send(doc);
}

void openPairing() {
  allowBonding(true);
  pairingUntil = std::max<uint32_t>(millis() + kPairingMs, 1);
  advertisingStale = true;
}

bool pairingOpen() { return pairingUntil != 0; }
bool hasBonds() { return bondCount() > 0; }

void forgetAll() {
  disconnect();
  ble_store_clear();
}

void disconnect() {
  const uint16_t handle = owner;
  if (handle == kNone) return;
  ble_gap_terminate(handle, BLE_ERR_REM_USER_CONN_TERM);
  for (int i = 0; i < 50 && owner != kNone; i++) delay(10);
}
}  // namespace ble_link
