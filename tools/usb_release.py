#!/usr/bin/env python3
"""Gives the AtomS3 back to Linux. After the emulator used it, /dev/ttyACM* does not return by itself."""
import fcntl, glob, os, struct, sys, time

USBDEVFS_IOCTL = 0xC0105512
USBDEVFS_CONNECT = 0x5517  # Attach the kernel driver to an interface.
for d in glob.glob("/sys/bus/usb/devices/*"):
    try:
        read = lambda name: open(f"{d}/{name}").read().strip()
        if (read("idVendor"), read("idProduct")) != ("303a", "1001"):
            continue
        node = f"/dev/bus/usb/{int(read('busnum')):03d}/{int(read('devnum')):03d}"
    except OSError:
        continue
    fd = os.open(node, os.O_RDWR)
    for interface in range(2):
        try:
            fcntl.ioctl(fd, USBDEVFS_IOCTL, struct.pack("iiP", interface, USBDEVFS_CONNECT, 0))
        except OSError as e:
            print(f"interface {interface}: {e}", file=sys.stderr)
    os.close(fd)
    for _ in range(50):
        if glob.glob(f"{d}/*/tty/*"):
            sys.exit(0)
        time.sleep(0.1)
sys.exit("no serial port")
