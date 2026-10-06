import argparse
import json
import struct
import zipfile


def check(path):
    result = {"native_libraries": [], "has_64_bit": False, "signed": False}
    with zipfile.ZipFile(path) as archive:
        result["signed"] = any(name.upper().endswith((".RSA", ".DSA", ".EC")) and name.startswith("META-INF/") for name in archive.namelist())
        for name in archive.namelist():
            if "/lib/" not in name or not name.endswith(".so"):
                continue
            data = archive.read(name)
            if data[:4] != b"\x7fELF":
                raise ValueError("Invalid ELF library")
            bits = data[4]
            endian = "<" if data[5] == 1 else ">"
            if bits == 2:
                offset = struct.unpack_from(endian + "Q", data, 32)[0]
                entry_size, count = struct.unpack_from(endian + "HH", data, 54)
                loads = [struct.unpack_from(endian + "IIQQQQQQ", data, offset + index * entry_size) for index in range(count)]
                loads = [row for row in loads if row[0] == 1]
                aligned = bool(loads) and all(row[7] >= 16384 and row[2] % 16384 == row[3] % 16384 for row in loads)
                if not aligned:
                    raise ValueError(f"64-bit library lacks 16KB alignment: {name}")
                result["has_64_bit"] = True
                result["native_libraries"].append({"path": name, "bits": 64, "elf_16k": aligned})
            else:
                result["native_libraries"].append({"path": name, "bits": 32})
        if any("/lib/armeabi-v7a/" in item["path"] for item in result["native_libraries"]) and not any("/lib/arm64-v8a/" in item["path"] for item in result["native_libraries"]):
            raise ValueError("Missing arm64-v8a counterpart")
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("bundle")
    args = parser.parse_args()
    print(json.dumps(check(args.bundle), indent=2))
