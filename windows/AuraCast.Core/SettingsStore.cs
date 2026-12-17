using AuraCast.Models;
using Microsoft.Data.Sqlite;

namespace AuraCast.Core;

public sealed class SettingsStore : IDisposable
{
    private readonly SqliteConnection _connection;

    public SettingsStore(string dbPath)
    {
        var dir = Path.GetDirectoryName(dbPath);
        if (!string.IsNullOrWhiteSpace(dir)) Directory.CreateDirectory(dir);
        _connection = new SqliteConnection($"Data Source={dbPath}");
        _connection.Open();
        EnsureSchema();
    }

    private void EnsureSchema()
    {
        using var cmd = _connection.CreateCommand();
        cmd.CommandText = """
            CREATE TABLE IF NOT EXISTS paired_phones (
                device_id TEXT PRIMARY KEY,
                device_name TEXT NOT NULL,
                last_ip TEXT NOT NULL,
                preferred_transport TEXT NOT NULL,
                encrypted_secret TEXT NOT NULL,
                paired_at TEXT NOT NULL,
                last_seen TEXT NOT NULL
            );
            CREATE TABLE IF NOT EXISTS app_preferences (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            );
            """;
        cmd.ExecuteNonQuery();
    }

    public void UpsertPairedPhone(PairedPhoneRecord phone)
    {
        using var cmd = _connection.CreateCommand();
        cmd.CommandText = """
            INSERT INTO paired_phones (device_id, device_name, last_ip, preferred_transport, encrypted_secret, paired_at, last_seen)
            VALUES ($id, $name, $ip, $transport, $secret, $pairedAt, $lastSeen)
            ON CONFLICT(device_id) DO UPDATE SET
                device_name = excluded.device_name,
                last_ip = excluded.last_ip,
                preferred_transport = excluded.preferred_transport,
                encrypted_secret = excluded.encrypted_secret,
                last_seen = excluded.last_seen;
            """;
        cmd.Parameters.AddWithValue("$id", phone.DeviceId);
        cmd.Parameters.AddWithValue("$name", phone.DeviceName);
        cmd.Parameters.AddWithValue("$ip", phone.LastIp);
        cmd.Parameters.AddWithValue("$transport", phone.PreferredTransport.ToString());
        cmd.Parameters.AddWithValue("$secret", phone.EncryptedSecretBase64);
        cmd.Parameters.AddWithValue("$pairedAt", phone.PairedAt.ToString("O"));
        cmd.Parameters.AddWithValue("$lastSeen", phone.LastSeen.ToString("O"));
        cmd.ExecuteNonQuery();
    }

    public IReadOnlyList<PairedPhoneRecord> GetPairedPhones()
    {
        var list = new List<PairedPhoneRecord>();
        using var cmd = _connection.CreateCommand();
        cmd.CommandText = "SELECT device_id, device_name, last_ip, preferred_transport, encrypted_secret, paired_at, last_seen FROM paired_phones ORDER BY last_seen DESC;";
        using var reader = cmd.ExecuteReader();
        while (reader.Read())
        {
            list.Add(new PairedPhoneRecord(
                DeviceId: reader.GetString(0),
                DeviceName: reader.GetString(1),
                LastIp: reader.GetString(2),
                PreferredTransport: Enum.TryParse<TransportMode>(reader.GetString(3), out var t) ? t : TransportMode.WIFI,
                EncryptedSecretBase64: reader.GetString(4),
                PairedAt: DateTimeOffset.Parse(reader.GetString(5)),
                LastSeen: DateTimeOffset.Parse(reader.GetString(6))
            ));
        }
        return list;
    }

    public void DeletePairedPhone(string deviceId)
    {
        using var cmd = _connection.CreateCommand();
        cmd.CommandText = "DELETE FROM paired_phones WHERE device_id = $id;";
        cmd.Parameters.AddWithValue("$id", deviceId);
        cmd.ExecuteNonQuery();
    }

    public void SetPreference(string key, string value)
    {
        using var cmd = _connection.CreateCommand();
        cmd.CommandText = """
            INSERT INTO app_preferences (key, value) VALUES ($k, $v)
            ON CONFLICT(key) DO UPDATE SET value = excluded.value;
            """;
        cmd.Parameters.AddWithValue("$k", key);
        cmd.Parameters.AddWithValue("$v", value);
        cmd.ExecuteNonQuery();
    }

    public string? GetPreference(string key)
    {
        using var cmd = _connection.CreateCommand();
        cmd.CommandText = "SELECT value FROM app_preferences WHERE key = $k LIMIT 1;";
        cmd.Parameters.AddWithValue("$k", key);
        return cmd.ExecuteScalar() as string;
    }

    public void ResetAll()
    {
        using var cmd = _connection.CreateCommand();
        cmd.CommandText = "DELETE FROM paired_phones; DELETE FROM app_preferences;";
        cmd.ExecuteNonQuery();
    }

    public void Dispose() => _connection.Dispose();
}
