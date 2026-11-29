"""Read-only ISO9660 inventory/compare for Phase 3. Never extracts or modifies images.

Reports contain metadata and optional hashes, never disc file contents.
This is a development audit, not proof of a particular NEXT release or bootability.
"""
import argparse
import hashlib
import json
from pathlib import Path

SECTOR = 2048


def dual32(data, offset):
    little = int.from_bytes(data[offset:offset + 4], 'little')
    if little != int.from_bytes(data[offset + 4:offset + 8], 'big'):
        raise ValueError('Mismatched ISO9660 endian fields')
    return little


def inventory(path, hash_files=False):
    path = Path(path)
    length = path.stat().st_size
    with path.open('rb') as image:
        def read(offset, size):
            if offset < 0 or size < 0 or offset + size > length:
                raise ValueError('ISO extent exceeds input image')
            image.seek(offset)
            data = image.read(size)
            if len(data) != size:
                raise ValueError('Truncated ISO extent')
            return data

        primary = None
        for sector in range(16, 80):
            descriptor = read(sector * SECTOR, SECTOR)
            if descriptor[1:7] != b'CD001\x01':
                raise ValueError('Expected 2048-byte-sector ISO9660 image')
            if descriptor[0] == 1:
                primary = descriptor
            if descriptor[0] == 255:
                break
        else:
            raise ValueError('No volume descriptor terminator')
        if primary is None:
            raise ValueError('Missing primary volume descriptor')
        blocks = dual32(primary, 80)
        if int.from_bytes(primary[128:130], 'little') != SECTOR or blocks * SECTOR > length:
            raise ValueError('Unsupported logical block size or volume length')
        files = {}
        visited = set()

        def directory(record, prefix='', depth=0):
            if depth > 32:
                raise ValueError('ISO directory nesting limit')
            extent, size = dual32(record, 2), dual32(record, 10)
            if extent in visited or size > 16 * 1024 * 1024:
                raise ValueError('Repeated or excessive ISO directory')
            visited.add(extent)
            data = read(extent * SECTOR, size)
            offset = 0
            while offset < len(data):
                n = data[offset]
                if n == 0:
                    offset = ((offset // SECTOR) + 1) * SECTOR
                    continue
                item = data[offset:offset + n]
                if n < 34 or len(item) != n or 33 + item[32] > n:
                    raise ValueError('Invalid directory record')
                offset += n
                name = item[33:33 + item[32]]
                if name in (b'\x00', b'\x01'):
                    continue
                name = name.decode('ascii').split(';')[0]
                if not name or name in ('.', '..') or any(x in name for x in '/\\\x00'):
                    raise ValueError('Unsafe ISO identifier')
                key = prefix + name
                if item[25] & 0x80:
                    raise ValueError('Multi-extent files require a separate implementation')
                if item[25] & 2:
                    directory(item, key + '/', depth + 1)
                else:
                    start, count = dual32(item, 2) * SECTOR, dual32(item, 10)
                    if start + count > blocks * SECTOR or key in files:
                        raise ValueError('Invalid file extent or duplicate identifier')
                    value = {'bytes': count, 'lba': start // SECTOR}
                    if hash_files:
                        digest = hashlib.sha256()
                        for position in range(0, count, 1024 * 1024):
                            digest.update(read(start + position, min(1024 * 1024, count - position)))
                        value['sha256'] = digest.hexdigest()
                    files[key] = value
                    if len(files) > 100_000:
                        raise ValueError('ISO file count limit')

        directory(primary[156:190])
        root_length = dual32(primary, 166)
        return {'name': path.name, 'image_bytes': length, 'volume_blocks': blocks,
                'root_directory_bytes': root_length,
                'rc4_detected_media': 'CD' if root_length & 0xffff == 2048 else 'DVD',
                'volume_label': primary[40:72].decode('ascii').rstrip(),
                'has_ncaa_boot_files': all(x in files for x in ('SYSTEM.CNF', 'SLUS_212.14')),
                'file_count': len(files), 'files': files}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('images', nargs='+', type=Path)
    parser.add_argument('--hash-files', action='store_true')
    parser.add_argument('--output', required=True, type=Path)
    args = parser.parse_args()
    # Protect user images even if --output accidentally names an input.
    if args.output.resolve() in {p.resolve() for p in args.images} or args.output.suffix.lower() != '.json':
        parser.error('Output must be a separate JSON report')
    results = [inventory(p, args.hash_files) for p in args.images]
    report = {'images': results}
    if len(results) == 2:
        before, after = (r['files'] for r in results)
        common = before.keys() & after.keys()
        report['comparison'] = {'added': sorted(after.keys() - before.keys()),
                                'removed': sorted(before.keys() - after.keys()),
                                'changed': sorted(k for k in common if before[k]['bytes'] != after[k]['bytes'] or
                                                  (args.hash_files and before[k]['sha256'] != after[k]['sha256'])),
                                'relocated': sum(before[k]['lba'] != after[k]['lba'] for k in common)}
    args.output.write_text(json.dumps(report, indent=2) + '\n')
    for result in results:
        print({k: v for k, v in result.items() if k != 'files'})
    if 'comparison' in report:
        print({k: len(v) if isinstance(v, list) else v for k, v in report['comparison'].items()})


if __name__ == '__main__':
    main()
