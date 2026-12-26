"""WAV-011: las copias de Android no deben llevar la cartera (wallet) ni el firmante remoto (bunker)."""
import sys, xml.etree.ElementTree as ET
A = '{http://schemas.android.com/apk/res/android}'
app = ET.parse('app/src/main/AndroidManifest.xml').getroot().find('application')
fails = []
if app.get(A + 'allowBackup') == 'true':
    for attr, f, sections in (('dataExtractionRules', 'data_extraction_rules', ('cloud-backup', 'device-transfer')), ('fullBackupContent', 'backup_rules', (None,))):
        if app.get(A + attr) != '@xml/' + f: fails.append(f'falta android:{attr}="@xml/{f}"'); continue
        root = ET.parse(f'app/src/main/res/xml/{f}.xml').getroot()
        for sec in sections:
            node = root if sec is None else root.find(sec)
            got = {(e.get('domain'), e.get('path')) for e in (node.findall('exclude') if node is not None else [])}
            for p in ('wallet.xml', 'bunker.xml'):
                if ('sharedpref', p) not in got: fails.append(f'{f}.xml {sec or ""}: no excluye {p}')
if fails: print('::error::' + '; '.join(fails)); sys.exit(1)
print('Copias de Android: sin cartera ni bunker')
