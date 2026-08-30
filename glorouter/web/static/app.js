document.addEventListener('DOMContentLoaded', () => {
    // Tab Switching
    const tabs = document.querySelectorAll('.tab');
    const panes = document.querySelectorAll('.tab-pane');

    tabs.forEach(tab => {
        tab.addEventListener('click', () => {
            tabs.forEach(t => t.classList.remove('active'));
            panes.forEach(p => p.classList.remove('active'));
            
            tab.classList.add('active');
            document.getElementById(`${tab.dataset.tab}-tab`).classList.add('active');
        });
    });

    // Data Fetching
    const fetchStatus = async () => {
        try {
            const res = await fetch('/api/status');
            const data = await res.json();
            
            // Info
            if (data.info) {
                document.getElementById('val-device-name').textContent = data.info.DeviceName || '--';
                document.getElementById('val-hw-version').textContent = data.info.HardwareVersion || '--';
                document.getElementById('val-sw-version').textContent = data.info.SoftwareVersion || '--';
            }

            // Status
            if (data.status) {
                const connStatus = data.status.ConnectionStatus === '901' ? 'Connected' : 'Disconnected';
                document.getElementById('val-connection').textContent = connStatus;
                
                const bars = data.status.SignalIcon || '0';
                document.getElementById('val-signal-bars').setAttribute('data-bars', bars);

                let netType = data.status.CurrentNetworkTypeEx;
                if(netType === '101') netType = 'LTE';
                else if(netType === '46') netType = '3G';
                else if(netType === '41') netType = '3G/WCDMA';
                else if(netType) netType = `Type ${netType}`;
                else netType = '--';
                
                document.getElementById('val-network-type').textContent = netType;
            }

            // Signal
            if (data.signal) {
                document.getElementById('val-rssi').textContent = data.signal.rssi || '-- dBm';
                document.getElementById('val-rsrp').textContent = data.signal.rsrp || '-- dBm';
                document.getElementById('val-sinr').textContent = data.signal.sinr || '-- dB';
            }

        } catch (e) {
            console.error("Failed to fetch status", e);
        }
    };

    const fetchSms = async () => {
        try {
            const res = await fetch('/api/sms');
            const data = await res.json();
            const listEl = document.getElementById('sms-list');
            listEl.innerHTML = '';

            if (data.messages && data.messages.length > 0) {
                data.messages.forEach(msg => {
                    const el = document.createElement('div');
                    el.className = `sms-item ${msg.Smstat === '0' ? 'unread' : ''}`;
                    el.innerHTML = `
                        <div class="sms-header">
                            <span class="sms-phone">${msg.Phone}</span>
                            <span class="sms-date">${msg.Date}</span>
                        </div>
                        <div class="sms-content">${msg.Content}</div>
                    `;
                    listEl.appendChild(el);
                });
            } else {
                listEl.innerHTML = '<div class="loading-spinner">No messages found.</div>';
            }
        } catch (e) {
            console.error("Failed to fetch SMS", e);
            document.getElementById('sms-list').innerHTML = '<div class="loading-spinner">Error loading messages.</div>';
        }
    };

    // SMS Sending
    document.getElementById('sms-send-btn').addEventListener('click', async () => {
        const phone = document.getElementById('sms-phone').value;
        const content = document.getElementById('sms-content').value;
        
        if(!phone || !content) {
            alert('Please enter phone and message content');
            return;
        }

        const btn = document.getElementById('sms-send-btn');
        const oldText = btn.textContent;
        btn.textContent = 'Sending...';
        btn.disabled = true;

        try {
            const res = await fetch('/api/sms/send', {
                method: 'POST',
                headers: {'Content-Type': 'application/json'},
                body: JSON.stringify({ phone, content })
            });
            if(res.ok) {
                document.getElementById('sms-phone').value = '';
                document.getElementById('sms-content').value = '';
                fetchSms();
                alert('SMS Sent successfully!');
            } else {
                alert('Failed to send SMS');
            }
        } catch(e) {
            alert('Error sending SMS');
        } finally {
            btn.textContent = oldText;
            btn.disabled = false;
        }
    });

    // Initial fetch and polling
    fetchStatus();
    fetchSms();
    
    // Poll status every 3 seconds
    setInterval(fetchStatus, 3000);
});
