import { Bluetooth, RefreshCw, Video, Wifi } from 'lucide-react';
import { useEffect, useState } from 'react';
import { streamApi } from '../../api/streamApi';

export default function NearbyCameras() {
  const [localCameras, setLocalCameras] = useState([]);
  const [bluetoothDevices, setBluetoothDevices] = useState([]);
  const [endpoints, setEndpoints] = useState([]);
  const [subnet, setSubnet] = useState('');
  const [scannedSubnet, setScannedSubnet] = useState('');
  const [scanningWifi, setScanningWifi] = useState(false);
  const [btError, setBtError] = useState('');
  const [wifiError, setWifiError] = useState('');

  const refreshLocalCameras = async () => {
    if (!navigator.mediaDevices?.enumerateDevices) return;
    try {
      const devices = await navigator.mediaDevices.enumerateDevices();
      setLocalCameras(devices.filter((d) => d.kind === 'videoinput'));
    } catch {
      // Ignore permission errors before camera prompt
    }
  };

  useEffect(() => {
    refreshLocalCameras();
  }, []);

  const scanBluetooth = async () => {
    setBtError('');
    if (!navigator.bluetooth?.requestDevice) {
      setBtError('Web Bluetooth is not supported in this browser. Use Chrome on localhost or HTTPS.');
      return;
    }
    try {
      const device = await navigator.bluetooth.requestDevice({ acceptAllDevices: true });
      setBluetoothDevices((prev) => {
        const filtered = prev.filter((d) => d.id !== device.id);
        return [{ id: device.id, name: device.name || 'Unnamed BLE device', connected: Boolean(device.gatt?.connected) }, ...filtered];
      });
    } catch (err) {
      if (err?.name !== 'NotFoundError') {
        setBtError(err?.message || 'Bluetooth scan failed.');
      }
    }
  };

  const scanWifi = async (event) => {
    event?.preventDefault();
    setScanningWifi(true);
    setWifiError('');
    setScannedSubnet('');
    setEndpoints([]);
    try {
      const result = await streamApi.discoverNetworkCameras(subnet.trim() || undefined);
      setScannedSubnet(result.subnet);
      setEndpoints(result.endpoints || []);
    } catch (err) {
      setWifiError(err.response?.data?.message || 'Unable to scan server subnet.');
    } finally {
      setScanningWifi(false);
    }
  };

  return (
    <section className="space-y-4 rounded-xl border border-slate-800 bg-slate-900 p-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="text-base font-semibold text-white">Cameras and network devices</h2>
          <p className="text-sm text-slate-400">
            Local cameras and Bluetooth devices come from this browser. The LAN check runs on the streaming server and can only reach its network.
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={refreshLocalCameras}
            className="inline-flex items-center gap-1.5 rounded-lg border border-slate-700 bg-slate-800 px-3 py-2 text-xs font-medium text-slate-200 hover:bg-slate-700"
          >
            <RefreshCw className="h-3.5 w-3.5" />
            Refresh Local
          </button>
          <button
            type="button"
            onClick={scanBluetooth}
            className="inline-flex items-center gap-1.5 rounded-lg border border-indigo-500/30 bg-indigo-500/15 px-3 py-2 text-xs font-medium text-indigo-300 hover:bg-indigo-500/25"
          >
            <Bluetooth className="h-3.5 w-3.5" />
            Scan Bluetooth
          </button>
        </div>
      </div>

      <p className="text-xs text-slate-400">
        For remote cameras, pair the phone with a stream in Live Publisher. A reachable port does not confirm a camera or a media URL.
      </p>
      <form onSubmit={scanWifi} className="flex flex-wrap items-center gap-2">
        <input
          type="text"
          value={subnet}
          onChange={(e) => setSubnet(e.target.value)}
          placeholder="Server subnet (e.g. 192.168.0)"
          className="w-72 rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-xs text-white placeholder-slate-500 focus:border-indigo-500 focus:outline-none"
        />
        <button
          type="submit"
          disabled={scanningWifi}
          className="inline-flex items-center gap-1.5 rounded-lg bg-indigo-600 px-3.5 py-2 text-xs font-semibold text-white hover:bg-indigo-500 disabled:opacity-50"
        >
          <Wifi className="h-3.5 w-3.5" />
          {scanningWifi ? 'Checking server LAN…' : 'Check server LAN'}
        </button>
      </form>

      {btError && <p role="alert" className="text-xs text-red-300">{btError}</p>}
      {wifiError && <p role="alert" className="text-xs text-red-300">{wifiError}</p>}

      <div className="grid gap-4 lg:grid-cols-3">
        <div className="rounded-lg border border-slate-800 bg-slate-950 p-4">
          <div className="flex items-center gap-2 text-xs font-semibold uppercase tracking-wider text-slate-400">
            <Video className="h-3.5 w-3.5 text-emerald-400" />
            Local & Continuity Cameras ({localCameras.length})
          </div>
          <ul className="mt-2.5 space-y-1.5 text-xs text-slate-300">
            {localCameras.length === 0 ? (
              <li className="text-slate-500">Click Preview camera above to grant permission and list local/Continuity cameras.</li>
            ) : (
              localCameras.map((cam, idx) => (
                <li key={cam.deviceId || idx} className="truncate rounded bg-slate-900 px-2.5 py-1.5">
                  {cam.label || `Camera ${idx + 1} (grant permission to view name)`}
                </li>
              ))
            )}
          </ul>
        </div>

        <div className="rounded-lg border border-slate-800 bg-slate-950 p-4">
          <div className="flex items-center gap-2 text-xs font-semibold uppercase tracking-wider text-slate-400">
            <Bluetooth className="h-3.5 w-3.5 text-indigo-400" />
            Bluetooth Devices ({bluetoothDevices.length})
          </div>
          <ul className="mt-2.5 space-y-1.5 text-xs text-slate-300">
            {bluetoothDevices.length === 0 ? (
              <li className="text-slate-500">Click Scan Bluetooth to discover nearby BLE devices (smart glasses, headsets).</li>
            ) : (
              bluetoothDevices.map((dev) => (
                <li key={dev.id} className="flex items-center justify-between gap-2 rounded bg-slate-900 px-2.5 py-1.5">
                  <span className="truncate font-medium text-white">{dev.name}</span>
                  <span className="shrink-0 font-mono text-[10px] text-slate-400">BLE</span>
                </li>
              ))
            )}
          </ul>
        </div>

        <div className="rounded-lg border border-slate-800 bg-slate-950 p-4">
          <div className="flex items-center gap-2 text-xs font-semibold uppercase tracking-wider text-slate-400">
            <Wifi className="h-3.5 w-3.5 text-amber-400" />
            Unverified server LAN endpoints ({endpoints.length})
          </div>
          <ul className="mt-2.5 space-y-1.5 text-xs text-slate-300">
            {endpoints.length === 0 ? (
              <li className="text-slate-500">
                {scannedSubnet
                  ? `No reachable services (554/8554) found on ${scannedSubnet}.0/24.`
                  : 'Open ports do not confirm a camera or a playable RTSP stream.'}
              </li>
            ) : (
              endpoints.map((cam) => (
                <li key={`${cam.ip}:${cam.port}`} className="flex items-center justify-between gap-2 rounded bg-slate-900 px-2.5 py-1.5">
                  <code className="truncate font-mono text-amber-300">{cam.ip}:{cam.port}</code>
                  <span>Port open · camera unverified</span>
                </li>
              ))
            )}
          </ul>
        </div>
      </div>
    </section>
  );
}
