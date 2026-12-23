package com.nhaceq.app.time;

import java.io.IOException;
import java.security.cert.Certificate;
import java.util.Collection;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertPathBuilder;
import java.security.cert.CertStore;
import java.security.cert.CertificateException;
import java.security.cert.CollectionCertStoreParameters;
import java.security.cert.PKIXBuilderParameters;
import java.security.cert.TrustAnchor;
import java.security.cert.X509CertSelector;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * Kiểm tra chứng chỉ HTTPS bằng hệ thống như bình thường. Chỉ khi hệ thống từ chối và đồng hồ máy
 * lệch so với giờ mạng thì mới kiểm tra lại, vẫn với các CA gốc của máy nhưng theo giờ mạng.
 */
public final class ClockTrustManager implements X509TrustManager {
    interface Clock {
        long now() throws IOException;
    }

    private static final long TOLERANCE_MS = 60_000;
    private static final String SERVER_AUTH = "1.3.6.1.5.5.7.3.1";
    private static final String ANY_USAGE = "2.5.29.37.0";

    public static final ClockTrustManager INSTANCE =
            new ClockTrustManager(systemTrustManager(), NetworkTime::require, System::currentTimeMillis);

    private final X509TrustManager system;
    private final Clock network;
    private final Clock device;

    ClockTrustManager(X509TrustManager system, Clock network, Clock device) {
        this.system = system;
        this.network = network;
        this.device = device;
    }

    /** Kiểm tra bằng trust như bình thường, chỉ khi giờ máy sai mới kiểm tra lại theo giờ mạng. */
    public static ClockTrustManager around(X509TrustManager trust) {
        return new ClockTrustManager(trust, INSTANCE.network, INSTANCE.device);
    }

    static X509TrustManager trustManager(Collection<? extends Certificate> roots)
            throws GeneralSecurityException {
        KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
        try {
            store.load(null, null);
        } catch (IOException e) {
            throw new GeneralSecurityException(e);
        }
        int index = 0;
        for (Certificate root : roots) {
            store.setCertificateEntry("root" + index++, root);
        }
        return trustManager(store);
    }

    public SSLSocketFactory socketFactory() {
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, new TrustManager[]{this}, null);
            return context.getSocketFactory();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static X509TrustManager systemTrustManager() {
        try {
            return trustManager((KeyStore) null);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** store null nghĩa là dùng kho chứng chỉ của hệ thống. */
    private static X509TrustManager trustManager(KeyStore store) throws GeneralSecurityException {
        TrustManagerFactory factory =
                TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(store);
        for (TrustManager manager : factory.getTrustManagers()) {
            if (manager instanceof X509TrustManager) {
                return (X509TrustManager) manager;
            }
        }
        throw new IllegalStateException("Không có X509TrustManager");
    }

    @Override
    public void checkServerTrusted(X509Certificate[] chain, String authType)
            throws CertificateException {
        try {
            system.checkServerTrusted(chain, authType);
        } catch (CertificateException rejected) {
            try {
                long now = network.now();
                if (Math.abs(now - device.now()) < TOLERANCE_MS) {
                    throw rejected; // giờ máy đúng nên chứng chỉ có vấn đề thật
                }
                verifyAt(chain, new Date(now));
            } catch (IOException | GeneralSecurityException e) {
                if (e != rejected) {
                    rejected.addSuppressed(e);
                }
                throw rejected;
            }
        }
    }

    private void verifyAt(X509Certificate[] chain, Date date) throws GeneralSecurityException {
        List<String> usages = chain[0].getExtendedKeyUsage();
        if (usages != null && !usages.contains(SERVER_AUTH) && !usages.contains(ANY_USAGE)) {
            throw new CertificateException("Chứng chỉ không dành cho máy chủ");
        }
        Set<TrustAnchor> anchors = new HashSet<>();
        for (X509Certificate issuer : system.getAcceptedIssuers()) {
            anchors.add(new TrustAnchor(issuer, null));
        }
        X509CertSelector leaf = new X509CertSelector();
        leaf.setCertificate(chain[0]);
        PKIXBuilderParameters parameters = new PKIXBuilderParameters(anchors, leaf);
        parameters.addCertStore(CertStore.getInstance("Collection",
                new CollectionCertStoreParameters(Arrays.asList(chain))));
        parameters.setRevocationEnabled(false); // hệ thống Android mặc định cũng không kiểm tra
        parameters.setDate(date);
        CertPathBuilder.getInstance("PKIX").build(parameters);
    }

    @Override
    public void checkClientTrusted(X509Certificate[] chain, String authType)
            throws CertificateException {
        system.checkClientTrusted(chain, authType);
    }

    @Override
    public X509Certificate[] getAcceptedIssuers() {
        return system.getAcceptedIssuers();
    }
}